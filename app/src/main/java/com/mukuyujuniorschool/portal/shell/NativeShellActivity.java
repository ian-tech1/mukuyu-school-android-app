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
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics;
import com.mukuyujuniorschool.portal.overview.OverviewController;
import com.mukuyujuniorschool.portal.overview.OverviewView;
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

    String role = "teacher";
    boolean online;
    String accountId;
    String schoolId = "";
    ShellFlags flags = ShellFlags.disabled();
    private TabRouter router = TabRouter.defaults();
    ShellDataGateway gateway;
    ShellSelection selection = new ShellSelection();
    private SyncStatusView syncStatusView;
    private PortalBackground backdrop;
    private TextView headerTerm;
    private TextView headerModule;
    private TextView headerNotifBadge;
    private TextView headerNewsBadge;
    String dashboardName;
    private java.util.List<com.mukuyujuniorschool.portal.structured
            .ClassSheetRow> lastMarksRows;
    String dashboardEmail;
    private FrameLayout content;
    private LinearLayout bottomBar;
    private String selectedRouteKey = "home";
    private final List<String> backStack = new ArrayList<String>();
    int loadToken;
    // Overview scope state: Interventions grade scope follows the
    // Overview grade until the user picks one in Interventions.
    private OverviewController overviewController;
    private Runnable overviewReload;
    private String interventionGradeId;
    private boolean interventionGradeChosen;
    private boolean interventionActiveOnly = true;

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
        // Portal has no permanent sync bar: this banner only shows
        // when offline or when work is waiting/conflicting/blocked
        // (see refreshSyncStatus), styled like the portal offline
        // banner. Sync centre stays reachable from the drawer and
        // the bottom Sync button.
        syncStatusView = new SyncStatusView(this);
        syncStatusView.setVisibility(View.GONE);
        syncStatusView.setOnClickListener(view -> selectRoute(ShellRoutes.SYNC_CENTRE, true));
        root.addView(syncStatusView);

        content = new FrameLayout(this);
        // Animated portal backdrop behind transparent page columns;
        // route views are layered above it in selectRoute().
        backdrop = new PortalBackground(this);
        content.addView(backdrop, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        // Slim app chrome, identical online/offline: the portal has
        // NO bottom navigation bar online (2026-12-21 live tour), so
        // this stays clearly app chrome — 52dp brand-navy, 44dp
        // navy-light buttons, 9sp paper labels: Back, Home, Refresh,
        // Sync, Offline, Updates, Downloads.
        bottomBar.setBackgroundColor(BrandTokens.NAVY);
        bottomBar.setPadding(dp(3), dp(4), dp(3), dp(4));
        root.addView(bottomBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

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
        // Foreground + online: send waiting changes now instead of
        // leaving them for the 30-minute periodic backstop.
        if (online) {
            com.mukuyujuniorschool.portal.sync.SyncScheduler
                    .scheduleSyncSoon(this);
        }
        if (syncStatusView != null) refreshSyncStatus();
        if (backdrop != null) {
            backdrop.setMotionEnabled(PortalUi.motionEnabled(this));
        }
    }

    @Override
    protected void onPause() {
        if (backdrop != null) backdrop.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (overviewController != null) overviewController.cancel();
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
        if (backdrop != null) backdrop.setRoute(routeKey);
        if (headerTerm != null) headerTerm.setText(headerTermLabel());
        if (headerModule != null) {
            ShellTabs.Tab tab = ShellTabs.byRouteKey(routeKey);
            headerModule.setText(tab == null ? "" : tab.title);
        }
        // Keep the backdrop (child 0); replace only the route view.
        while (content.getChildCount() > 1) content.removeViewAt(1);
        content.addView(routeContent(routeKey), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        buildBottomBar();
        // The Sync screen is the sync status: never duplicate the
        // amber banner above it (Ian's 2026-12-21 screenshot).
        if (syncStatusView != null && isSyncRoute(routeKey)) {
            syncStatusView.setVisibility(View.GONE);
        } else {
            refreshSyncStatus();
        }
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
        if (ShellRoutes.HOMEWORK.equals(routeKey)) {
            return new ParityScreens(this).homework();
        }
        if (ShellRoutes.EVENTS.equals(routeKey)) {
            return new ParityScreens(this).events();
        }
        if (ShellRoutes.TEXTBOOKS.equals(routeKey)) {
            return new ParityScreens(this).textbooks();
        }
        if (ShellRoutes.MEETINGS.equals(routeKey)) {
            return new ParityScreens(this).meetings();
        }
        if (ShellRoutes.DOCUMENTS.equals(routeKey)) {
            return new ParityScreens(this).documents();
        }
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
                return new ParityScreens(this).servicesHub(readOnly);
            case "timetable":
                return new ParityScreens(this).timetable();
            case "analysis":
                return new ParityScreens(this).analysis();
            case "results":
                return new ParityScreens(this).results();
            case "marklists":
                return new ParityScreens(this).markLists();
            case "students-progress":
                return new ParityScreens(this).studentsProgress();
            case "staff":
                return new ParityScreens(this).staff();
            case "notifications":
                return new ParityScreens(this).notifications();
            case "newsletters":
                return new ParityScreens(this).newsletters();
            case "parent-feedback":
                return new ParityScreens(this).parentFeedback();
            case "textbooks":
                return new ParityScreens(this).textbooks();
            case "documents":
                return new ParityScreens(this).documents();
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

    /** Document upload picker (ParityScreens documents screen). */
    interface DocumentPickCallback {
        void onPicked(android.net.Uri uri);
    }

    static final int REQUEST_DOCUMENT_PICK = 4712;
    DocumentPickCallback documentPickCallback;

    void pickDocument(DocumentPickCallback callback) {
        documentPickCallback = callback;
        android.content.Intent intent = new android.content.Intent(
                android.content.Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{
                "application/pdf", "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-powerpoint",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "image/png", "image/jpeg", "image/gif", "image/webp",
                "text/plain", "text/csv"});
        try {
            startActivityForResult(intent, REQUEST_DOCUMENT_PICK);
        } catch (Exception failure) {
            documentPickCallback = null;
            showMessage("No file picker is available on this device.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_DOCUMENT_PICK) {
            DocumentPickCallback callback = documentPickCallback;
            documentPickCallback = null;
            if (callback != null && resultCode == RESULT_OK && data != null
                    && data.getData() != null) {
                callback.onPicked(data.getData());
            }
        }
    }

    boolean isStaff() {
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
        // Portal Overview order (dashboard-view.tsx): eyebrow,
        // viewing line, greeting, meta, teacher workspace,
        // Notifications/Newsletters cards, section tab bar, command
        // card, period/scope card, Textbooks banner, school mean,
        // KPI tiles, awards, mark-entry progress, then Performance,
        // Data quality and Interventions sections in one long page.
        // All values from the local Room replica.
        final LinearLayout column = pageColumn();
        column.addView(PortalUi.eyebrow(this, "SCHOOL OVERVIEW", BrandTokens.INFO));
        final TextView viewing = PortalUi.bodySemibold(this, "");
        viewing.setTextColor(BrandTokens.BRASS);
        PortalUi.topMargin(viewing, 6);
        column.addView(viewing);
        final TextView greeting = PortalUi.serifHeading(this,
                greetingWord() + ",", 30);
        PortalUi.topMargin(greeting, 8);
        column.addView(greeting);
        final TextView meta = PortalUi.muted(this, metaLine(null, null));
        PortalUi.topMargin(meta, 8);
        column.addView(meta);

        if ("teacher".equals(role)) {
            LinearLayout workspaceCard = PortalUi.shadowCard(this);
            PortalUi.topMargin(workspaceCard, 24);
            workspaceCard.addView(PortalUi.eyebrow(this, "ROLE WORKSPACE",
                    BrandTokens.INFO));
            TextView wsTitle = PortalUi.cardTitle(this,
                    "Your teaching workspace");
            PortalUi.topMargin(wsTitle, 6);
            workspaceCard.addView(wsTitle);
            LinearLayout wsButtons = PortalUi.row(this);
            PortalUi.topMargin(wsButtons, 12);
            Button openMarks = PortalUi.smallPrimaryButton(this, "Open marks");
            openMarks.setOnClickListener(v -> selectRoute("marks", true));
            wsButtons.addView(openMarks, PortalUi.weighted());
            Button openTimetable = PortalUi.smallGhostButton(this,
                    "Open timetable");
            openTimetable.setOnClickListener(
                    v -> selectRoute("timetable", true));
            LinearLayout.LayoutParams ttParams = PortalUi.weighted();
            ttParams.leftMargin = dp(8);
            wsButtons.addView(openTimetable, ttParams);
            workspaceCard.addView(wsButtons);
            Button openAttendance = PortalUi.secondaryButton(this,
                    "Open attendance & services");
            openAttendance.setOnClickListener(
                    v -> selectRoute("services", true));
            workspaceCard.addView(openAttendance);
            column.addView(workspaceCard);
        }

        LinearLayout notifications = PortalUi.shadowCard(this);
        notifications.setMinimumHeight(dp(96));
        PortalUi.topMargin(notifications, 24);
        LinearLayout notifRow = PortalUi.row(this);
        notifRow.addView(PortalUi.cardTitle(this, "Notifications"),
                PortalUi.weighted());
        final TextView unreadChip = PortalUi.chipInfo(this, "0 unread");
        notifRow.addView(unreadChip);
        notifications.addView(notifRow);
        TextView notifBody = PortalUi.muted(this,
                "In-app notices, parent messages and read receipts");
        PortalUi.topMargin(notifBody, 6);
        notifications.addView(notifBody);
        notifications.setOnClickListener(
                view -> selectRoute("notifications", true));
        column.addView(notifications);

        LinearLayout newsletters = PortalUi.shadowCard(this);
        newsletters.setMinimumHeight(dp(96));
        PortalUi.topMargin(newsletters, 12);
        LinearLayout newsRow = PortalUi.row(this);
        newsRow.addView(PortalUi.cardTitle(this, "Newsletters"),
                PortalUi.weighted());
        final TextView newsChip = PortalUi.chip(this, "0 unread");
        newsRow.addView(newsChip);
        newsletters.addView(newsRow);
        TextView newsBody = PortalUi.muted(this,
                "Publish class or school updates for parents and students");
        PortalUi.topMargin(newsBody, 6);
        newsletters.addView(newsBody);
        newsletters.setOnClickListener(
                view -> selectRoute("newsletters", true));
        column.addView(newsletters);

        final ScrollView pageScroll = scroll(column);
        final LinearLayout overviewSection = new LinearLayout(this);
        overviewSection.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout performanceSection = new LinearLayout(this);
        performanceSection.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout dataQualitySection = new LinearLayout(this);
        dataQualitySection.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout interventionsSection = new LinearLayout(this);
        interventionsSection.setOrientation(LinearLayout.VERTICAL);

        // Portal sticky section tab bar: rounded-xl, paper, p-8.
        // Sections anchor-scroll in the same long page, as online.
        LinearLayout tabs = PortalUi.row(this);
        tabs.setBackground(PortalUi.rounded(BrandTokens.PAPER,
                BrandTokens.LINE, PortalUi.RADIUS_XL, this));
        tabs.setElevation(dp(1));
        tabs.setPadding(dp(8), dp(8), dp(8), dp(8));
        PortalUi.topMargin(tabs, 24);
        tabs.addView(segmentTab("Overview", true,
                () -> scrollToSection(pageScroll, overviewSection)),
                PortalUi.weighted());
        tabs.addView(segmentTab("Performance", false,
                () -> scrollToSection(pageScroll, performanceSection)),
                PortalUi.weighted());
        tabs.addView(segmentTab("Data quality", false,
                () -> scrollToSection(pageScroll, dataQualitySection)),
                PortalUi.weighted());
        tabs.addView(segmentTab("Interventions", false,
                () -> scrollToSection(pageScroll, interventionsSection)),
                PortalUi.weighted());
        column.addView(tabs);
        column.addView(overviewSection);

        // Command card
        LinearLayout command = PortalUi.shadowCard(this);
        PortalUi.topMargin(command, 24);
        command.addView(eyebrow("OVERVIEW WORKSPACE"));
        TextView commandTitle = PortalUi.serifHeading(this,
                "Work faster with your school data", 24);
        PortalUi.topMargin(commandTitle, 6);
        command.addView(commandTitle);
        java.text.SimpleDateFormat timeFormat =
                new java.text.SimpleDateFormat("HH:mm", Locale.UK);
        timeFormat.setTimeZone(
                java.util.TimeZone.getTimeZone("Africa/Nairobi"));
        final TextView commandSub = PortalUi.muted(this,
                "Last refreshed " + timeFormat.format(new java.util.Date()));
        PortalUi.topMargin(commandSub, 8);
        command.addView(commandSub);
        final LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setVisibility(View.GONE);
        Button refreshData = PortalUi.secondaryButton(this, "Refresh data");
        refreshData.setOnClickListener(v -> {
            online = isOnlineNow();
            selectRoute("home", false);
            refreshSyncStatus();
        });
        tools.addView(refreshData);
        Button syncNow = PortalUi.secondaryButton(this, "Sync and conflicts");
        syncNow.setOnClickListener(
                v -> selectRoute(ShellRoutes.SYNC_CENTRE, true));
        tools.addView(syncNow);
        final Button toolsToggle = PortalUi.secondaryButton(this, "Show tools");
        toolsToggle.setOnClickListener(v -> {
            boolean show = tools.getVisibility() != View.VISIBLE;
            tools.setVisibility(show ? View.VISIBLE : View.GONE);
            toolsToggle.setText(show ? "Hide tools" : "Show tools");
        });
        command.addView(toolsToggle);
        command.addView(tools);
        overviewSection.addView(command);

        // Period / scope card
        LinearLayout period = PortalUi.shadowCard(this);
        PortalUi.topMargin(period, 24);
        period.addView(PortalUi.eyebrow(this,
                "ACADEMIC PERIOD AND CLASS SCOPE", BrandTokens.INFO));
        TextView periodTitle = PortalUi.serifHeading(this,
                "Choose year, term, grade and stream", 24);
        PortalUi.topMargin(periodTitle, 6);
        period.addView(periodTitle);
        TextView periodSub = PortalUi.muted(this,
                "KPIs and every section below follow this year, term, "
                        + "grade and stream, computed from the records "
                        + "on this device. Top class compares grades in "
                        + "the selected term; Top stream compares streams "
                        + "in the selected grade.");
        PortalUi.topMargin(periodSub, 8);
        period.addView(periodSub);
        final TextView scopeLine = PortalUi.bodySemibold(this, "");
        PortalUi.topMargin(scopeLine, 8);
        period.addView(scopeLine);
        // Real portal scope selects (year/term/grade/stream), shared
        // with Enter marks/Learners so the whole app stays in scope.
        if (gateway != null) {
            ShellSelectionView scopePicker = new ShellSelectionView(
                    this, gateway, selection,
                    new ShellSelectionView.Listener() {
                        @Override public void onSelectionChanged(
                                ShellSelection changed) {
                            persistSelection();
                            if (headerTerm != null) {
                                headerTerm.setText(headerTermLabel());
                            }
                            scopeLine.setText(scopeLabel());
                            viewing.setText("Viewing " + scopeLabel());
                            if (overviewReload != null) {
                                overviewReload.run();
                            }
                        }
                    },
                    ShellSelectionView.Field.YEAR,
                    ShellSelectionView.Field.TERM,
                    ShellSelectionView.Field.GRADE,
                    ShellSelectionView.Field.STREAM);
            period.addView(scopePicker);
        }
        overviewSection.addView(period);

        // Textbooks banner (teacher/admin, as online)
        if (isStaff()) {
            LinearLayout banner = PortalUi.shadowCard(this);
            PortalUi.topMargin(banner, 24);
            LinearLayout bannerRow = PortalUi.row(this);
            TextView tile = new TextView(this);
            tile.setText("\uD83D\uDCD6");
            tile.setTextSize(20);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(PortalUi.rounded(BrandTokens.NAVY, 0,
                    PortalUi.RADIUS_XL, this));
            bannerRow.addView(tile,
                    new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout bannerText = new LinearLayout(this);
            bannerText.setOrientation(LinearLayout.VERTICAL);
            bannerText.setPadding(dp(12), 0, 0, 0);
            bannerText.addView(PortalUi.cardTitle(this, "Textbooks"));
            bannerText.addView(PortalUi.muted(this,
                    "Share one textbook with several learners at once"));
            bannerRow.addView(bannerText, PortalUi.weighted());
            TextView arrow = PortalUi.bodySemibold(this, "\u2192");
            arrow.setTextColor(BrandTokens.INFO);
            bannerRow.addView(arrow);
            banner.addView(bannerRow);
            banner.setOnClickListener(v -> selectRoute("textbooks", true));
            overviewSection.addView(banner);
        }

        // KPI tiles 2x2, portal labels/order
        LinearLayout kpiRow1 = PortalUi.row(this);
        PortalUi.topMargin(kpiRow1, 24);
        final TextView learnerTile = kpiTile(kpiRow1,
                "Learners in selected scope", "\u2014");
        final TextView meanTile = kpiTile(kpiRow1, "School mean", "\u2014");
        overviewSection.addView(kpiRow1);
        LinearLayout kpiRow2 = PortalUi.row(this);
        PortalUi.topMargin(kpiRow2, 12);
        final TextView topClassTile = kpiTile(kpiRow2, "Top class", "\u2014");
        final TextView topStreamTile = kpiTile(kpiRow2, "Top stream", "\u2014");
        overviewSection.addView(kpiRow2);
        final TextView kpiScopeNote = PortalUi.muted(this, "");
        PortalUi.topMargin(kpiScopeNote, 8);
        overviewSection.addView(kpiScopeNote);
        final LinearLayout meanByYear = new LinearLayout(this);
        meanByYear.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(meanByYear, 24);
        overviewSection.addView(meanByYear);

        // Awards + mark-entry progress (filled on load)
        final LinearLayout awards = PortalUi.card(this);
        PortalUi.topMargin(awards, 24);
        overviewSection.addView(awards);
        final LinearLayout markEntry = PortalUi.card(this);
        PortalUi.topMargin(markEntry, 24);
        overviewSection.addView(markEntry);

        column.addView(performanceSection);
        column.addView(dataQualitySection);
        column.addView(interventionsSection);

        // Scoped Overview/Interventions figures from Room. The scope
        // selects above reload this; Interventions has its own grade
        // scope + active-only toggle. Errors render inline.
        if (gateway != null) {
            if (overviewController == null) {
                overviewController = new OverviewController(
                        gateway, accountId, schoolId);
            }
            final int dashboardToken = loadToken;
            overviewReload = () -> {
                if (dashboardToken != loadToken) return;
                OverviewAnalytics.Scope scope =
                        new OverviewAnalytics.Scope();
                scope.yearId = selection.yearId;
                scope.termId = selection.termId;
                scope.gradeId = selection.gradeId;
                scope.streamId = selection.streamId;
                scope.interventionGradeId = interventionGradeChosen
                        ? interventionGradeId : selection.gradeId;
                scope.interventionActiveOnly = interventionActiveOnly;
                final String effectiveInterventionGrade =
                        scope.interventionGradeId;
                overviewController.load(scope,
                        new OverviewController.Callback() {
                            @Override public void onResult(
                                    OverviewAnalytics.Result result) {
                                if (dashboardToken != loadToken) return;
                                learnerTile.setText(Integer.toString(
                                        result.learnerCount));
                                meanTile.setText(result.schoolMean == null
                                        ? "\u2014"
                                        : formatScore(result.schoolMean));
                                topClassTile.setText(
                                        result.topClassLabel == null
                                                ? "\u2014"
                                                : result.topClassLabel
                                                        + " \u00b7 "
                                                        + formatScore(
                                                                result.topClassMean));
                                topStreamTile.setText(
                                        result.topStreamLabel == null
                                                ? "\u2014"
                                                : result.topStreamLabel
                                                        + " \u00b7 "
                                                        + formatScore(
                                                                result.topStreamMean));
                                kpiScopeNote.setText(result.scopeLabel
                                        + " \u00b7 " + result.recordedMarks
                                        + " recorded marks, missing marks "
                                        + "excluded");
                                OverviewView.renderMeanByYear(
                                        NativeShellActivity.this, meanByYear,
                                        result);
                                OverviewView.renderSections(
                                        NativeShellActivity.this, awards,
                                        markEntry, performanceSection,
                                        dataQualitySection,
                                        interventionsSection, result,
                                        effectiveInterventionGrade,
                                        interventionActiveOnly,
                                        new OverviewView.Listener() {
                                            @Override public void
                                                    onInterventionScopeChanged(
                                                            String gradeId,
                                                            boolean activeOnly) {
                                                interventionGradeChosen = true;
                                                interventionGradeId = gradeId;
                                                interventionActiveOnly =
                                                        activeOnly;
                                                if (overviewReload != null) {
                                                    overviewReload.run();
                                                }
                                            }

                                            @Override public void showMessage(
                                                    String message) {
                                                NativeShellActivity.this
                                                        .showMessage(message);
                                            }
                                        });
                            }

                            @Override public void onError(String message) {
                                if (dashboardToken != loadToken) return;
                                learnerTile.setText("\u2014");
                                meanTile.setText("\u2014");
                                topClassTile.setText("\u2014");
                                topStreamTile.setText("\u2014");
                                kpiScopeNote.setText("");
                                meanByYear.removeAllViews();
                                OverviewView.renderError(
                                        NativeShellActivity.this, awards,
                                        markEntry, performanceSection,
                                        dataQualitySection,
                                        interventionsSection, message);
                            }
                        });
            };
        }

        if (gateway == null) {
            commandSub.setText("Offline mode is not set up on this device "
                    + "yet. Sign in online and finish offline setup before "
                    + "relying on this app without internet.");
            return pageScroll;
        }
        final int token = loadToken;
        gateway.loadDashboard(new ShellCallback<ShellDataGateway.DashboardData>() {
            @Override public void onResult(ShellDataGateway.DashboardData data) {
                if (token != loadToken) return;
                if (data.viewingLabel != null
                        && selection.termLabel == null) {
                    viewing.setText(data.viewingLabel);
                    scopeLine.setText(data.viewingLabel.replace("Viewing ", ""));
                }
                if (data.fullName != null && !data.fullName.trim().isEmpty()) {
                    greeting.setText(greetingWord() + ", "
                            + data.fullName.trim());
                    dashboardName = data.fullName;
                }
                dashboardEmail = data.email;
                meta.setText(metaLine(data.schoolName, data.fullName));
                unreadChip.setText(data.unreadNotifications + " unread");
                newsChip.setText(data.unreadNewsletters + " unread");
                updateHeaderBadges(data.unreadNotifications,
                        data.unreadNewsletters);
                if (data.readiness != null && data.readiness.isReady()) {
                    commandSub.setText(commandSub.getText()
                            + " \u00b7 OFFLINE MODE READY");
                }
            }
        });
        if (overviewReload != null) overviewReload.run();
        return pageScroll;
    }

    private void scrollToSection(final ScrollView scroll, final View section) {
        scroll.post(() -> scroll.smoothScrollTo(0, section.getTop()));
    }

    private TextView kpiTile(LinearLayout row, String label, String value) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, this));
        tile.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView labelView = PortalUi.muted(this, label);
        labelView.setTextSize(12);
        labelView.setTypeface(PortalUi.sans(this, 600));
        tile.addView(labelView);
        TextView valueView = PortalUi.serifHeading(this, value, 30);
        PortalUi.topMargin(valueView, 8);
        tile.addView(valueView);
        LinearLayout.LayoutParams params = PortalUi.weighted();
        params.rightMargin = dp(12);
        row.addView(tile, params);
        return valueView;
    }

    private Button segmentTab(String label, boolean selected,
            final Runnable action) {
        Button tab = new Button(this);
        tab.setText(label);
        tab.setAllCaps(false);
        tab.setTextSize(14);
        tab.setTypeface(PortalUi.sans(this, 600));
        tab.setSingleLine(true);
        tab.setMinHeight(dp(40));
        tab.setPadding(dp(8), dp(10), dp(8), dp(10));
        tab.setTextColor(selected ? BrandTokens.PAPER : BrandTokens.NAVY);
        tab.setBackground(PortalUi.rounded(
                selected ? BrandTokens.NAVY : 0, 0, 999, this));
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
        if (hour < 21) return "Good evening";
        return "Good night";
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
        column.addView(bodyText("Signed in as "
                + com.mukuyujuniorschool.portal.parity.ParityAnalytics
                        .roleLabel(role)
                + (accountId == null ? " · offline mode not set up"
                        : " · offline account on this device")
                + (online ? " · online" : " · offline")));
        // Portal Settings leads with account/school cards; display
        // and offline controls follow.
        new ParityScreens(this).fillSettings(column);
        LinearLayout displayCard = PortalUi.card(this);
        PortalUi.topMargin(displayCard, 24);
        displayCard.addView(PortalUi.eyebrow(this, "DISPLAY"));
        TextView displayTitle = PortalUi.cardTitle(this, "Quick display");
        PortalUi.topMargin(displayTitle, 6);
        displayCard.addView(displayTitle);
        column.addView(displayCard);
        final Button density = actionButton(densityLabel(), null);
        density.setOnClickListener(view -> {
            boolean compact = !ShellFlags.fromContext(this).compactDensity();
            ShellFlags.saveCompactDensity(this, compact);
            flags = ShellFlags.fromContext(this);
            density.setText(densityLabel());
            showMessage(compact ? "Compact tables on" : "Comfortable tables on");
        });
        displayCard.addView(density);
        final TextView zoomLabel = bodyText(zoomLabel());
        displayCard.addView(zoomLabel);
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
        LinearLayout.LayoutParams zoomInParams =
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        zoomInParams.leftMargin = dp(8);
        zoomRow.addView(zoomIn, zoomInParams);
        displayCard.addView(zoomRow);
        final Button motion = actionButton(motionLabel(), null);
        motion.setOnClickListener(view -> {
            boolean on = !ShellFlags.fromContext(this).animatedBackground();
            ShellFlags.saveAnimatedBackground(this, on);
            flags = ShellFlags.fromContext(this);
            motion.setText(motionLabel());
            if (backdrop != null) {
                backdrop.setMotionEnabled(PortalUi.motionEnabled(this));
            }
            showMessage(on ? "Background motion on"
                    : "Background motion off");
        });
        displayCard.addView(motion);
        LinearLayout offlineCard = PortalUi.card(this);
        PortalUi.topMargin(offlineCard, 24);
        offlineCard.addView(PortalUi.eyebrow(this, "OFFLINE"));
        TextView offlineTitle = PortalUi.cardTitle(this,
                "Offline mode and sync");
        PortalUi.topMargin(offlineTitle, 6);
        offlineCard.addView(offlineTitle);
        offlineCard.addView(actionButton("Sync and conflicts",
                () -> selectRoute(ShellRoutes.SYNC_CENTRE, true)));
        offlineCard.addView(actionButton("Offline setup",
                () -> selectRoute(ShellRoutes.FIRST_SYNC, true)));
        if (online) {
            offlineCard.addView(actionButton("Open school portal",
                    () -> openPortal("settings")));
        }
        column.addView(offlineCard);
        column.addView(bodyText("School settings, staff accounts and policy "
                + "remain in the school portal for now."));
        return scroll(column);
    }

    private String motionLabel() {
        return flags.animatedBackground()
                ? "Background motion: on (tap to turn off)"
                : "Background motion: off (tap to turn on)";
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
        column.addView(heading("Enter marks"));
        column.addView(bodyText("Learners stay in roll order. Choose the "
                + "year and term. A learner's marks are kept from "
                + "Grade 7 through Grade 9."));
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
                // Portal order: PeriodBar (year/term), then
                // Grade / Stream / Subject / Exam selects.
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.SUBJECT, ShellSelectionView.Field.EXAM);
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
        sheet.setRemarksListener(new MarksEntryView.RemarksListener() {
            @Override public void onSaveRemarks(
                    java.util.Map<String, String> remarks) {
                if (readOnly) {
                    showMessage("Read-only offline. Remarks were not changed.");
                    return;
                }
                if (!selection.completeForMarks()) {
                    showMessage("Choose " + joinMissing(selection.missingForMarks())
                            + " first.");
                    return;
                }
                status.setText("Saving remarks on this device…");
                gateway.saveRemarks(selection.copy(), remarks,
                        new ShellCallback<MarksRepository.RemarkResult>() {
                            @Override public void onResult(
                                    MarksRepository.RemarkResult result) {
                                status.setText("Remarks saved on this device: "
                                        + result.saved + " changed, "
                                        + result.cleared + " cleared, "
                                        + result.unchanged + " unchanged. "
                                        + "Waiting to sync until you are online.");
                                refreshSyncStatus();
                            }
                        });
            }
        });
        column.addView(sheet);
        column.addView(actionButton("Fill blanks from the previous CAT", () -> {
            if (readOnly) {
                showMessage("Read-only offline. Marks were not changed.");
                return;
            }
            if (!selection.completeForMarks()) {
                showMessage("Choose " + joinMissing(selection.missingForMarks())
                        + " first.");
                return;
            }
            gateway.loadPreviousCat(selection.copy(),
                    new ShellCallback<ShellDataGateway.PreviousCat>() {
                        @Override public void onResult(
                                ShellDataGateway.PreviousCat previous) {
                            if (previous.examName == null) {
                                showMessage("There is no earlier CAT to copy from.");
                                return;
                            }
                            int copied = sheet.fillBlanks(previous.scores);
                            status.setText(copied > 0
                                    ? "Filled " + copied + " blank score"
                                            + (copied == 1 ? "" : "s") + " from "
                                            + previous.examName
                                            + ". Save this subject to keep them."
                                    : "No blank scores had a " + previous.examName
                                            + " mark to copy.");
                        }
                    });
        }));
        Button downloadCsv = PortalUi.downloadButton(this,
                "Download this sheet (CSV)", BrandTokens.DOWNLOAD_GREEN);
        downloadCsv.setOnClickListener(v -> downloadMarksCsv(status));
        column.addView(downloadCsv);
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

    /** Portal "Download this sheet (CSV)", from the local sheet. */
    private void downloadMarksCsv(final TextView status) {
        if (lastMarksRows == null || lastMarksRows.isEmpty()) {
            showMessage("Load a marks sheet first.");
            return;
        }
        final java.util.List<com.mukuyujuniorschool.portal.structured
                .ClassSheetRow> rows = lastMarksRows;
        final String title = selection.marksTitle();
        new Thread(() -> {
            try {
                StringBuilder csv = new StringBuilder();
                csv.append("No.,Learner,Admission no.,Score\n");
                int roll = 0;
                for (com.mukuyujuniorschool.portal.structured.ClassSheetRow
                        row : rows) {
                    roll++;
                    csv.append(roll).append(',')
                            .append(csvCell(row.fullName)).append(',')
                            .append(csvCell(row.admissionNumber)).append(',')
                            .append(row.score == null ? ""
                                    : formatScore(row.score))
                            .append('\n');
                }
                java.io.File file = new java.io.File(getCacheDir(),
                        "marks-sheet.csv");
                java.io.FileOutputStream out =
                        new java.io.FileOutputStream(file);
                try {
                    out.write(csv.toString().getBytes("UTF-8"));
                } finally {
                    out.close();
                }
                com.mukuyujuniorschool.portal.reports.ReportFileActions
                        .saveToDownloads(this, file,
                                title + ".csv", "text/csv");
                runOnUiThread(() -> status.setText(
                        "Saved to Downloads/Mukuyu Junior School: "
                                + title + ".csv"));
            } catch (Exception failure) {
                runOnUiThread(() -> showMessage(
                        "CSV download failed: " + failure.getMessage()));
            }
        }).start();
    }

    private static String csvCell(String value) {
        if (value == null) return "";
        String cell = value;
        // Spreadsheet formula-injection guard, as on the website.
        if (!cell.isEmpty() && "=+-@".indexOf(cell.charAt(0)) >= 0) {
            cell = "'" + cell;
        }
        if (cell.contains(",") || cell.contains("\"")
                || cell.contains("\n")) {
            cell = "\"" + cell.replace("\"", "\"\"") + "\"";
        }
        return cell;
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
                        lastMarksRows = data.rows;
                        sheet.showSheet(selection.marksTitle(), data.rows, data.bands);
                        gateway.loadRemarks(selection.copy(),
                                new ShellCallback<java.util.Map<String, String>>() {
                                    @Override public void onResult(
                                            java.util.Map<String, String> remarks) {
                                        if (request != loadToken) return;
                                        sheet.showRemarks(remarks);
                                    }
                                });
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
        android.graphics.drawable.GradientDrawable heroBg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable
                                .Orientation.TL_BR,
                        new int[]{BrandTokens.NAVY, BrandTokens.HERO_MID,
                                BrandTokens.HERO_END});
        heroBg.setCornerRadius(PortalUi.dpFloat(this, PortalUi.RADIUS_3XL));
        hero.setBackground(heroBg);
        hero.setElevation(dp(3));
        hero.setPadding(dp(24), dp(24), dp(24), dp(24));
        hero.addView(PortalUi.eyebrow(this,
                "SCHOOL OFFICE \u00b7 CONNECTED WORKFLOWS", BrandTokens.BRASS_SOFT));
        TextView heroTitle = PortalUi.serifHeading(this, "School Services", 30);
        heroTitle.setTextColor(BrandTokens.ON_NAVY);
        PortalUi.topMargin(heroTitle, 8);
        hero.addView(heroTitle);
        TextView heroSub = PortalUi.muted(this,
                "Attendance, homework, family engagement, staff requests, "
                        + "learner support and progress tools\u2014kept "
                        + "separate from existing marks and timetable "
                        + "records.");
        heroSub.setTextColor(BrandTokens.withAlpha(0xFFFFFFFF, 204));
        PortalUi.topMargin(heroSub, 8);
        hero.addView(heroSub);
        column.addView(hero);
        // Section card: rounded-2xl, p-20, shadow-card (spec 7).
        LinearLayout sectionCard = PortalUi.shadowCard(this);
        sectionCard.setPadding(dp(20), dp(20), dp(20), dp(20));
        PortalUi.topMargin(sectionCard, 24);
        column.addView(sectionCard);
        sectionCard.addView(PortalUi.eyebrow(this, "01 \u00b7 DAILY ROLL"));
        TextView sectionTitle = PortalUi.serifHeading(this,
                "Learner attendance", 24);
        PortalUi.topMargin(sectionTitle, 6);
        sectionCard.addView(sectionTitle);
        TextView sectionSub = PortalUi.muted(this,
                "Daily register from records on this device. "
                        + "Other School Services remain in the "
                        + "school portal.");
        PortalUi.topMargin(sectionSub, 6);
        sectionCard.addView(sectionSub);
        if (readOnly) {
            sectionCard.addView(bodyText("Offline, read-only. The register "
                    + "can be viewed but not changed in this mode."));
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
        sectionCard.addView(picker);
        sectionCard.addView(status);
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
        sectionCard.addView(register);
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
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.LEARNER, ShellSelectionView.Field.EXAM);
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
        final SyncCentreView centre = new SyncCentreView(this);
        centre.setListener(new SyncCentreView.Listener() {
            @Override public void onRetryRequested() {
                // Waiting is not failed: prepare waiting + failed
                // changes (backoff cleared), then actually run sync.
                gateway.retryFailed(new ShellCallback<Integer>() {
                    @Override public void onResult(Integer ready) {
                        online = isOnlineNow();
                        com.mukuyujuniorschool.portal.sync.SyncScheduler
                                .scheduleSyncSoon(NativeShellActivity.this);
                        showMessage(ready == 0
                                ? (online
                                        ? "Checking the school system for updates…"
                                        : "You are offline. Changes will send "
                                                + "when you reconnect.")
                                : (online
                                        ? "Sending " + ready + " waiting change"
                                                + (ready == 1 ? "" : "s") + " now…"
                                        : ready + " change(s) ready. They send "
                                                + "automatically when you reconnect."));
                        loadSyncCentre(centre);
                        refreshSyncStatus();
                    }
                });
            }
            @Override public void onKeepMine(ConflictEntity conflict) {
                resolveConflict(centre, conflict, true);
            }
            @Override public void onUseServer(ConflictEntity conflict) {
                resolveConflict(centre, conflict, false);
            }
        });
        loadSyncCentre(centre);
        return centre;
    }

    private void loadSyncCentre(final SyncCentreView centre) {
        final int request = ++loadToken;
        gateway.loadSyncCentre(new ShellCallback<ShellDataGateway.SyncCentreData>() {
            @Override public void onResult(ShellDataGateway.SyncCentreData data) {
                if (request != loadToken) return;
                String headline = SyncStatusFormatter.headline(
                        ShellSyncStatusMapper.stateFor(data.status, online),
                        ShellSyncStatusMapper.pendingCount(data.status),
                        ShellSyncStatusMapper.conflictCount(data.status),
                        ShellSyncStatusMapper.blockedCount(data.status));
                String detail = SyncStatusFormatter.lastSyncLine(
                        ShellSyncStatusMapper.lastSyncEpochMs(data.status))
                        + (online ? "" : "\nOffline: changes stay safely on "
                                + "this device until you reconnect.");
                // Surface the real reason, never silent waiting.
                String error = null;
                if (data.status != null
                        && data.status.lastErrorMessage != null
                        && !data.status.lastErrorMessage.trim().isEmpty()
                        && ShellSyncStatusMapper.pendingCount(data.status)
                                + ShellSyncStatusMapper.blockedCount(data.status) > 0) {
                    error = "Last attempt: " + data.status.lastErrorMessage;
                }
                centre.show(data.counts, data.conflicts, headline, detail, error);
            }
        });
    }

    private void resolveConflict(final SyncCentreView centre,
                                 ConflictEntity conflict, boolean keepMine) {
        gateway.resolveConflict(conflict, keepMine, new ShellCallback<Boolean>() {
            @Override public void onResult(Boolean done) {
                if (keepMine) {
                    com.mukuyujuniorschool.portal.sync.SyncScheduler
                            .scheduleSyncSoon(NativeShellActivity.this);
                }
                showMessage(keepMine
                        ? "Your version will be sent again on the next sync."
                        : "School system version applied on this device.");
                loadSyncCentre(centre);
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

    /**
     * Portal header, exact portal measurements (portal.tsx):
     * px-16 py-12, hamburger size-10 rounded-lg, term truncate
     * text-base muted, network pill h-8 px-2 text-[11px] good/warn,
     * h-10 rounded-full px-3 text-xs pills with labels hidden below
     * the portal sm breakpoint (640dp) — icon-only on phone width so
     * nothing clips (Ian's 2026-12-21 screenshot: Display pill cut
     * off, term invisible because every label was forced visible).
     */
    private View brandHeader() {
        boolean wide = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density >= 640f;
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(BrandTokens.CARD);
        header.setPadding(dp(wide ? 16 : 8), dp(12), dp(wide ? 16 : 8), dp(12));
        Button menu = new Button(this);
        menu.setText("\u2630");
        menu.setTextSize(18);
        menu.setTypeface(PortalUi.sans(this, 400));
        menu.setTextColor(BrandTokens.NAVY);
        menu.setPadding(0, 0, 0, 0);
        menu.setMinWidth(0);
        menu.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_LG, this));
        menu.setElevation(dp(1));
        menu.setContentDescription("Open menu");
        menu.setOnClickListener(view -> selectRoute(ShellRoutes.MORE, true));
        header.addView(menu, new LinearLayout.LayoutParams(dp(40), dp(40)));
        headerTerm = new TextView(this);
        headerTerm.setText(headerTermLabel());
        headerTerm.setTextColor(BrandTokens.MUTED);
        headerTerm.setTextSize(16);
        headerTerm.setTypeface(PortalUi.sans(this, 400));
        headerTerm.setSingleLine(true);
        headerTerm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams termParams = PortalUi.weighted();
        termParams.leftMargin = dp(8);
        termParams.rightMargin = dp(8);
        header.addView(headerTerm, termParams);
        // Portal NetworkStatusIndicator: h-8, px-2, 11px semibold,
        // good tint online / warn tint offline, 8dp dot.
        boolean narrow = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density < 412f;
        TextView network = new TextView(this);
        // At 360dp the full label plus four icon pills squeezed the
        // term to a few characters; below 412dp the pill is the
        // coloured dot only (portal hides labels below sm too).
        network.setText(narrow ? "\u25cf"
                : online ? "\u25cf Network" : "\u25cf Offline");
        network.setContentDescription(online ? "Online" : "Offline");
        network.setTextSize(11);
        network.setTypeface(PortalUi.sans(this, 600));
        network.setTextColor(online ? BrandTokens.GOOD : BrandTokens.WARN);
        network.setGravity(Gravity.CENTER);
        network.setSingleLine(true);
        network.setBackground(PortalUi.rounded(
                BrandTokens.withAlpha(online ? BrandTokens.GOOD : BrandTokens.WARN, 18),
                BrandTokens.withAlpha(online ? BrandTokens.GOOD : BrandTokens.WARN, 70),
                999, this));
        network.setPadding(dp(8), 0, dp(8), 0);
        header.addView(network, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)));
        if (wide) {
            // Live portal top bar centre: TERM, Network, "Offline
            // copy", Notifications, Newsletters (2026-12-21 tour).
            TextView offlineCopy = new TextView(this);
            offlineCopy.setText("Offline copy");
            offlineCopy.setTextSize(11);
            offlineCopy.setTypeface(PortalUi.sans(this, 600));
            offlineCopy.setTextColor(BrandTokens.WARN);
            offlineCopy.setGravity(Gravity.CENTER);
            offlineCopy.setSingleLine(true);
            offlineCopy.setBackground(PortalUi.rounded(
                    BrandTokens.withAlpha(BrandTokens.WARN, 18),
                    BrandTokens.withAlpha(BrandTokens.WARN, 70), 999, this));
            offlineCopy.setPadding(dp(8), 0, dp(8), 0);
            LinearLayout.LayoutParams copyParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
            copyParams.leftMargin = dp(6);
            header.addView(offlineCopy, copyParams);
        }
        headerNotifBadge = headerPill(header, "\uD83D\uDD14",
                wide ? "Notifications" : null, "Notifications",
                () -> selectRoute("notifications", true));
        headerNewsBadge = headerPill(header, "\uD83D\uDCF0",
                wide ? "Newsletters" : null, "Newsletters",
                () -> selectRoute("newsletters", true));
        if (wide) {
            // Live portal right side: current module label, then
            // Colour and Display pills.
            headerModule = new TextView(this);
            ShellTabs.Tab current = ShellTabs.byRouteKey(selectedRouteKey);
            headerModule.setText(current == null ? "" : current.title);
            headerModule.setTextSize(12);
            headerModule.setTypeface(PortalUi.sans(this, 600));
            headerModule.setTextColor(BrandTokens.MUTED);
            headerModule.setSingleLine(true);
            LinearLayout.LayoutParams moduleParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            moduleParams.leftMargin = dp(10);
            header.addView(headerModule, moduleParams);
        }
        headerPill(header, "\uD83C\uDFA8", wide ? "Colour" : null,
                "Colour settings", () -> selectRoute("settings", true));
        headerPill(header, "\u2699", wide ? "Display" : null,
                "Display settings", () -> selectRoute("settings", true));
        wrap.addView(header);
        wrap.addView(PortalUi.divider(this, BrandTokens.LINE));
        return wrap;
    }

    /**
     * Portal h-10 rounded-full header pill (px-3, gap-1.5, text-xs
     * semibold, shadow-sm). Label null = icon-only below sm, exactly
     * like the portal. Returns its badge view.
     */
    private TextView headerPill(LinearLayout header, String icon,
            String label, String description, final Runnable action) {
        LinearLayout pill = PortalUi.row(this);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, 999, this));
        boolean narrowPill = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density < 412f;
        int pillPad = label == null ? (narrowPill ? 6 : 8) : 12;
        pill.setPadding(dp(pillPad), 0, dp(pillPad), 0);
        pill.setElevation(dp(1));
        pill.setClickable(true);
        pill.setFocusable(true);
        pill.setContentDescription(description);
        TextView iconText = new TextView(this);
        iconText.setText(icon);
        iconText.setTextSize(14);
        iconText.setGravity(Gravity.CENTER);
        pill.addView(iconText);
        if (label != null) {
            TextView text = new TextView(this);
            text.setText(label);
            text.setTextSize(12);
            text.setTypeface(PortalUi.sans(this, 600));
            text.setTextColor(BrandTokens.NAVY);
            LinearLayout.LayoutParams textParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            textParams.leftMargin = dp(6);
            pill.addView(text, textParams);
        }
        TextView badge = new TextView(this);
        badge.setTextSize(11);
        badge.setTypeface(PortalUi.sans(this, 700));
        badge.setTextColor(BrandTokens.NAVY);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(PortalUi.rounded(BrandTokens.BRASS_SOFT, 0, 999, this));
        badge.setPadding(dp(6), dp(1), dp(6), dp(1));
        badge.setVisibility(View.GONE);
        LinearLayout.LayoutParams badgeParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeParams.leftMargin = dp(6);
        pill.addView(badge, badgeParams);
        pill.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        params.leftMargin = dp(6);
        header.addView(pill, params);
        return badge;
    }

    void updateHeaderBadges(int notifications, int newsletters) {
        if (headerNotifBadge != null) {
            headerNotifBadge.setText(Integer.toString(notifications));
            headerNotifBadge.setVisibility(
                    notifications > 0 ? View.VISIBLE : View.GONE);
        }
        if (headerNewsBadge != null) {
            headerNewsBadge.setText(Integer.toString(newsletters));
            headerNewsBadge.setVisibility(
                    newsletters > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private String scopeLabel() {
        StringBuilder out = new StringBuilder();
        if (selection != null && selection.termLabel != null) {
            out.append(selection.termLabel);
        }
        if (selection != null && selection.yearLabel != null) {
            if (out.length() > 0) out.append(" · ");
            out.append(selection.yearLabel);
        }
        if (out.length() > 0) out.append(" · ");
        out.append(selection != null && selection.gradeLabel != null
                ? selection.gradeLabel : "All grades");
        out.append(" · ");
        out.append(selection != null && selection.streamLabel != null
                ? selection.streamLabel : "All streams");
        return out.toString();
    }

    private String headerTermLabel() {
        String term = selection == null ? null : selection.termLabel;
        String year = selection == null ? null : selection.yearLabel;
        if (term != null && year != null) return term + " " + year;
        if (term != null) return term;
        if (year != null) return year;
        return "Mukuyu JSS";
    }

    private boolean isSyncRoute(String routeKey) {
        return ShellRoutes.SYNC_CENTRE.equals(routeKey)
                || ShellRoutes.CONFLICTS.equals(routeKey);
    }

    private void refreshSyncStatus() {
        if (syncStatusView == null) return;
        if (isSyncRoute(selectedRouteKey)) {
            syncStatusView.setVisibility(View.GONE);
            return;
        }
        if (gateway == null) {
            syncStatusView.show(SyncStatusFormatter.State.NOT_SET_UP, 0, 0, 0, null);
            syncStatusView.setVisibility(View.VISIBLE);
            return;
        }
        gateway.loadSyncStatus(new ShellDataGateway.Callback<SyncStatus>() {
            @Override public void onResult(SyncStatus status) {
                syncStatusView.show(status, online);
                int attention = ShellSyncStatusMapper.pendingCount(status)
                        + ShellSyncStatusMapper.conflictCount(status)
                        + ShellSyncStatusMapper.blockedCount(status);
                syncStatusView.setVisibility(!online || attention > 0
                        ? View.VISIBLE : View.GONE);
            }
            @Override public void onError(String message) {
                syncStatusView.show(SyncStatusFormatter.State.ERROR, 0, 0, 0, null);
                syncStatusView.setVisibility(View.VISIBLE);
            }
        });
        gateway.loadDashboard(new ShellCallback<ShellDataGateway.DashboardData>() {
            @Override public void onResult(ShellDataGateway.DashboardData data) {
                dashboardName = data.fullName;
                dashboardEmail = data.email;
                updateHeaderBadges(data.unreadNotifications,
                        data.unreadNewsletters);
            }
            @Override public void onError(String message) { }
        });
    }

    void openPortal(String routeKey) {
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
        // Identical labels/order/style to the online app bottom bar.
        bottomBar.addView(navButton("\u2039 Back", () -> onBackPressed()));
        bottomBar.addView(navButton("Home", () -> selectRoute(
                isStaff() ? "home" : "results", true)));
        bottomBar.addView(navButton("Refresh", () -> {
            online = isOnlineNow();
            selectRoute(selectedRouteKey, false);
            refreshSyncStatus();
        }));
        bottomBar.addView(navButton("Sync",
                () -> selectRoute(ShellRoutes.SYNC_CENTRE, true)));
        bottomBar.addView(navButton("Offline",
                () -> selectRoute(ShellRoutes.FIRST_SYNC, true)));
        bottomBar.addView(navButton("Updates", () -> startActivity(
                new Intent(this,
                        com.mukuyujuniorschool.portal.UpdatesActivity.class))));
        bottomBar.addView(navButton("Downloads", () -> startActivity(
                new Intent(this,
                        com.mukuyujuniorschool.portal.DownloadsActivity.class))));
    }

    private Button navButton(String label, final Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setEnabled(true);
        button.setAlpha(1f);
        button.setPadding(0, 0, 0, 0);
        button.setMinWidth(0);
        // Seven labels share 360dp; large system font would
        // ellipsize "Downloads" away, so step the size down.
        button.setTextSize(getResources().getConfiguration().fontScale
                > 1.1f ? 8 : 9);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setTypeface(PortalUi.sans(this, 400));
        button.setMinHeight(dp(44));
        button.setIncludeFontPadding(false);
        button.setTextColor(BrandTokens.ON_NAVY);
        button.setBackground(PortalUi.rounded(
                BrandTokens.NAVY_LIGHT, 0, 4, this));
        button.setContentDescription(label);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        params.leftMargin = dp(1);
        params.rightMargin = dp(1);
        button.setLayoutParams(params);
        return button;
    }

    /**
     * Portal drawer: 320dp navy panel over a black/50 scrim, logo +
     * MKJ chip + serif title head, h56 rounded-xl nav rows (active:
     * teal-to-amber gradient, brass border, 3dp left bar), footer.
     */
    private View moreContent() {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x80000000);
        scrim.setOnClickListener(view -> onBackPressed());
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(BrandTokens.NAVY);
        column.setElevation(dp(16));
        column.setClickable(true);
        LinearLayout head = PortalUi.row(this);
        head.setPadding(dp(20), dp(20), dp(20), dp(20));
        ImageView logo = new ImageView(this);
        logo.setImageResource(
                com.mukuyujuniorschool.portal.R.drawable.mukuyu_school_brand);
        logo.setContentDescription("Mukuyu Junior School");
        logo.setBackground(PortalUi.rounded(BrandTokens.WHITE, 0, 999, this));
        logo.setPadding(dp(2), dp(2), dp(2), dp(2));
        head.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        LinearLayout titleRow = PortalUi.row(this);
        TextView title = PortalUi.serifHeading(this, "Mukuyu JSS", 20);
        title.setTextColor(BrandTokens.PAPER);
        titleRow.addView(title);
        TextView mkj = new TextView(this);
        mkj.setText("MKJ");
        mkj.setTextColor(0xFFFFF4C4);
        mkj.setTextSize(11);
        mkj.setTypeface(PortalUi.serif(this, 700));
        mkj.setLetterSpacing(0.18f);
        mkj.setBackground(PortalUi.rounded(0x33FFFFFF, 0x6B8FEAFF, 6, this));
        mkj.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams mkjParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        mkjParams.leftMargin = dp(8);
        titleRow.addView(mkj, mkjParams);
        titles.addView(titleRow);
        TextView sub = new TextView(this);
        sub.setText("Exam portal");
        sub.setTextColor(BrandTokens.BRASS_SOFT);
        sub.setTextSize(16);
        sub.setTypeface(PortalUi.sans(this, 400));
        titles.addView(sub);
        head.addView(titles, PortalUi.weighted());
        Button close = new Button(this);
        close.setText("\u2715");
        close.setTextSize(16);
        close.setTypeface(PortalUi.sans(this, 400));
        close.setTextColor(BrandTokens.PAPER);
        close.setPadding(0, 0, 0, 0);
        close.setBackground(PortalUi.rounded(0, 0, PortalUi.RADIUS_LG, this));
        close.setContentDescription("Close menu");
        close.setOnClickListener(view -> onBackPressed());
        head.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));
        column.addView(head);
        column.addView(PortalUi.divider(this,
                BrandTokens.withAlpha(0xFFFFFFFF, 26)));
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(16), dp(16), dp(16), dp(16));
        for (ShellTabs.Tab tab : ShellTabs.visibleFor(role)) {
            nav.addView(menuRow(tab.title,
                    tab.routeKey.equals(selectedRouteKey),
                    () -> selectRoute(tab.routeKey, true)));
        }
        nav.addView(menuRow("Sync and conflicts", false,
                () -> selectRoute(ShellRoutes.SYNC_CENTRE, true)));
        nav.addView(menuRow("Offline setup", false,
                () -> selectRoute(ShellRoutes.FIRST_SYNC, true)));
        if (online) {
            nav.addView(menuRow("Open school portal", false,
                    () -> openPortal(selectedRouteKey)));
        }
        column.addView(nav);
        column.addView(PortalUi.divider(this,
                BrandTokens.withAlpha(0xFFFFFFFF, 38)));
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(dp(20), dp(20), dp(20), dp(20));
        TextView footerRole = new TextView(this);
        footerRole.setText(dashboardName != null
                && !dashboardName.trim().isEmpty()
                ? dashboardName.trim()
                : role == null ? "" : role.replace('_', ' '));
        footerRole.setTextColor(BrandTokens.PAPER);
        footerRole.setTextSize(18);
        footerRole.setTypeface(PortalUi.sans(this, 600));
        footer.addView(footerRole);
        TextView footerSub = new TextView(this);
        footerSub.setText(dashboardEmail != null
                && !dashboardEmail.trim().isEmpty()
                ? dashboardEmail.trim()
                : online ? "Online" : "Offline on this device");
        footerSub.setTextColor(BrandTokens.withAlpha(BrandTokens.PAPER, 204));
        footerSub.setTextSize(16);
        footerSub.setSingleLine(true);
        footerSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        footerSub.setTypeface(PortalUi.sans(this, 400));
        footer.addView(footerSub);
        Button signOut = new Button(this);
        signOut.setText("Sign out");
        signOut.setAllCaps(false);
        signOut.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        signOut.setTextSize(16);
        signOut.setTypeface(PortalUi.sans(this, 600));
        signOut.setTextColor(BrandTokens.BRASS_SOFT);
        signOut.setMinHeight(dp(48));
        signOut.setPadding(0, 0, 0, 0);
        signOut.setBackground(PortalUi.rounded(0, 0, PortalUi.RADIUS_LG, this));
        signOut.setContentDescription("Sign out");
        signOut.setOnClickListener(view -> signOutOffline());
        footer.addView(signOut);
        column.addView(footer);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BrandTokens.NAVY);
        scroll.addView(column);
        int drawerWidth = Math.min(dp(320),
                getResources().getDisplayMetrics().widthPixels - dp(16));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                drawerWidth, FrameLayout.LayoutParams.MATCH_PARENT);
        params.gravity = Gravity.START;
        scrim.addView(scroll, params);
        return scrim;
    }

    private View menuRow(String label, boolean selected,
            final Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (selected) {
            android.graphics.drawable.GradientDrawable gradient =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable
                                    .Orientation.LEFT_RIGHT,
                            new int[]{0x402DD4BF, 0x33FBBF24});
            gradient.setCornerRadius(
                    PortalUi.dpFloat(this, PortalUi.RADIUS_XL));
            gradient.setStroke(dp(1), BrandTokens.DRAWER_ACTIVE_BORDER);
            row.setBackground(gradient);
        }
        // Bar slot always present so labels do not shift sideways
        // between selected and unselected rows.
        View bar = new View(this);
        bar.setBackgroundColor(selected
                ? BrandTokens.DRAWER_ACTIVE_BAR : 0x00000000);
        row.addView(bar, new LinearLayout.LayoutParams(dp(3), dp(40)));
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setTextSize(20);
        button.setTypeface(PortalUi.sans(this, 700));
        button.setTextColor(BrandTokens.withAlpha(BrandTokens.PAPER, 230));
        button.setMinHeight(dp(56));
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(PortalUi.rounded(0, 0, PortalUi.RADIUS_XL, this));
        button.setContentDescription(label + (selected ? ", selected" : ""));
        button.setOnClickListener(view -> action.run());
        row.addView(button, PortalUi.weighted());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        row.setLayoutParams(params);
        return row;
    }

    /** Portal footer sign-out: clears the offline session only;
     *  enrolment, records and pending work are preserved. */
    private void signOutOffline() {
        try {
            new com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager(
                    new com.mukuyujuniorschool.portal.offlineauth
                            .SharedPreferencesOfflineAuthStorage(this),
                    new com.mukuyujuniorschool.portal.offlineauth
                            .KeystoreOuterWrap(),
                    new com.mukuyujuniorschool.portal.offlineauth
                            .AndroidAuthClock()).clearSession();
        } catch (RuntimeException ignored) {
            // Still leave the shell; PIN unlock re-checks session.
        }
        startActivity(new Intent(this, OfflineSetupActivity.class));
        finish();
    }

    LinearLayout pageColumn() {
        // Portal main: px-16 py-24 over the animated backdrop
        // (transparent here so the beams show through the paper).
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(24), dp(16), dp(24));
        return column;
    }

    ScrollView scroll(View child) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(child);
        return scroll;
    }

    TextView heading(String text) {
        TextView view = PortalUi.serifHeading(this, text, 30);
        view.setGravity(Gravity.START);
        view.setContentDescription(text);
        return view;
    }

    TextView eyebrow(String text) {
        return PortalUi.eyebrow(this, text);
    }

    TextView bodyText(String text) {
        TextView view = PortalUi.muted(this, text);
        PortalUi.topMargin(view, 8);
        return view;
    }

    Button actionButton(String label, final Runnable action) {
        Button button = PortalUi.secondaryButton(this, label);
        if (action != null) {
            button.setOnClickListener(view -> action.run());
        }
        return button;
    }

    Button primaryButton(String label, final Runnable action) {
        Button button = PortalUi.primaryButton(this, label);
        if (action != null) {
            button.setOnClickListener(view -> action.run());
        }
        return button;
    }

    void showMessage(String message) {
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

    void persistSelection() {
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

    int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
