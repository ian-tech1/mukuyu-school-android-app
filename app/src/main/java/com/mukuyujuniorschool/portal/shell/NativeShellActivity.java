package com.mukuyujuniorschool.portal.shell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.mukuyujuniorschool.portal.MainActivity;
import com.mukuyujuniorschool.portal.UpdateManager;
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

    /** Only a live validated session may open cached school data. */
    static boolean sessionAllowsShell(
            com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager
                    .SessionStatus status) {
        return status == com.mukuyujuniorschool.portal.offlineauth
                .OfflineAuthManager.SessionStatus.VALID;
    }

    /**
     * Resume recheck decision (test seam): an account-bound shell
     * may stay in the foreground only while its session is still
     * VALID. Expiry, authorisation lapse, sign-out (NONE), scope
     * mismatch or corruption while backgrounded all send the user
     * back through PIN setup / online sign-in. No account (no
     * gateway, no cached data surface) and the instrumentation
     * gateway keep the existing onCreate behaviour.
     */
    static boolean resumeRequiresSessionGate(boolean hasAccount,
                                             boolean testGateway,
                                             com.mukuyujuniorschool.portal
                                                     .offlineauth
                                                     .OfflineAuthManager
                                                     .SessionStatus status) {
        return hasAccount && !testGateway
                && !sessionAllowsShell(status);
    }

    /**
     * Setup/PIN intent that remembers where the user was heading,
     * so unlock reopens that route (e.g. Report cards from a
     * results deep link) instead of always landing on Overview.
     */
    private Intent offlineSetupIntent() {
        Intent setup = new Intent(this, OfflineSetupActivity.class);
        setup.putExtra(OfflineSetupActivity.EXTRA_RETURN_ROUTE,
                selectedRouteKey);
        return setup;
    }

    /** Fail closed: unknown role sees no tabs (never staff by default).
     *  Derived from the validated offline session when the launcher
     *  did not persist one. */
    String role;
    boolean online;
    String accountId;
    String schoolId = "";
    /** Role the offline session was scoped to (intent extra, may be
     *  null); kept so onResume can revalidate the same scope. */
    private String sessionRole;
    /** onCreate just validated; the immediately following onResume
     *  need not validate twice. Consumed once. */
    private boolean sessionCheckedInOnCreate;
    private UpdateManager updateManager;
    /** Resume gate already redirected; never start setup twice. */
    private boolean sessionGateRedirected;
    ShellFlags flags = ShellFlags.disabled();
    private TabRouter router = TabRouter.defaults();
    ShellDataGateway gateway;
    ShellSelection selection = new ShellSelection();
    private SyncStatusView syncStatusView;
    private PortalBackground backdrop;
    private TextView headerTerm;
    private TextView headerModule;
    private TextView headerNotifBadge;
    private LinearLayout headerNetworkPill;
    private View headerNetworkDot;
    private TextView headerNetworkLabel;
    private com.mukuyujuniorschool.portal.sync.ConnectivityWatcher
            connectivityWatcher;
    private TextView headerNewsBadge;
    private int unreadNotifications;
    private int unreadNewsletters;
    String dashboardName;
    private java.util.List<com.mukuyujuniorschool.portal.structured
            .ClassSheetRow> lastMarksRows;
    // Unsaved marks draft (this activity only, account+selection
    // keyed): changing selection/route stashes typed cells here and
    // returning to the same sheet restores them instead of silently
    // discarding them. Never persisted to prefs (learner data).
    private String marksDraftKey;
    private java.util.Map<String, String> marksDraftScores;
    private java.util.Map<String, String> marksDraftRemarks;
    private String marksDraftMaximum;
    private MarksEntryView activeMarksSheet;
    /** Selection key of the sheet currently shown (typing between a
     *  picker change and its reload still belongs to the old sheet).
     *  Set only when a sheet load lands, never when it is requested:
     *  stashing a draft under the incoming selection would restore
     *  one subject's typed scores onto another subject's sheet. */
    private String activeMarksKey;
    /** Selection the on-screen sheet was loaded for. Save, remarks,
     *  fill-blanks, merit and CSV bind to this, not to the live
     *  picker selection, which may already have moved on while the
     *  old sheet is still visible during its reload. */
    private ShellSelection loadedMarksSelection;

    /**
     * True when the on-screen sheet belongs to the live selection.
     * When false the caller must not save/fill/export the visible
     * rows under the new selection; the typed cells stay stashed
     * as a draft for the sheet they were typed on.
     */
    private boolean marksSheetBoundToSelection(MarksEntryView sheet) {
        if (loadedMarksSelection != null
                && loadedMarksSelection.sameMarksScope(selection)) {
            return true;
        }
        stashMarksDraft(sheet);
        showMessage("The selection changed and the marks sheet is "
                + "reloading. Nothing was saved under the new "
                + "selection; typed marks are kept as a draft for "
                + "the previous sheet.");
        return false;
    }

    private String marksDraftKeyFor(ShellSelection sel) {
        return String.valueOf(accountId) + "|" + sel.yearId + "|"
                + sel.termId + "|" + sel.examId + "|" + sel.gradeId
                + "|" + sel.streamId + "|" + sel.subjectId;
    }

    private void stashMarksDraft(MarksEntryView sheet) {
        if (sheet == null || activeMarksKey == null) return;
        // Only the loaded sheet's key: falling back to the live
        // selection would key typed cells under the incoming
        // sheet and restore them onto the wrong subject.
        String sheetKey = activeMarksKey;
        if (sheet.unsavedCount() == 0) {
            if (sheetKey.equals(marksDraftKey)) {
                marksDraftKey = null;
                marksDraftScores = null;
                marksDraftRemarks = null;
                marksDraftMaximum = null;
            }
            return;
        }
        marksDraftKey = sheetKey;
        marksDraftScores = sheet.draftScores();
        marksDraftRemarks = sheet.draftRemarks();
        marksDraftMaximum = sheet.draftMaximum();
    }
    String dashboardEmail;
    private FrameLayout content;
    private LinearLayout bottomBar;
    private String selectedRouteKey = "home";
    private String drawerReturnRouteKey = "home";
    private boolean fullscreen;
    private final List<String> backStack = new ArrayList<String>();
    int loadToken;
    // Overview scope state: Interventions grade scope follows the
    // Overview grade until the user picks one in Interventions.
    private OverviewController overviewController;
    private Runnable overviewReload;
    private String interventionGradeId;
    private boolean interventionGradeChosen;
    private boolean interventionActiveOnly = true;
    private boolean dashboardScopeInitialized;
    private OverviewView.FocusController focusController;
    // Last loaded Overview KPIs for one scope, kept for this shell
    // session so rebuilding the dashboard (tab switch, retry) shows
    // figures immediately instead of blank tiles while Room reloads.
    // Only reused when the year/term/grade/stream scope still matches.
    private String cachedKpiScope;
    private final String[] cachedKpiValues = new String[4];
    private final String[] cachedKpiHints = new String[4];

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
        String intentRole = null;
        if (intent != null) {
            intentRole = intent.getStringExtra(EXTRA_ROLE);
            if (intentRole != null && !intentRole.trim().isEmpty()) {
                role = intentRole.trim();
            } else {
                intentRole = null;
            }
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
        // Offline-auth gate (reliability audit): cached school data
        // opens only under a live, account/school/role-scoped offline
        // session. READY state, a cached account id, the shell flag
        // or a portal/network failure never bypass it. The gateway
        // (and therefore any sensitive data load) is created only
        // after this passes; otherwise OfflineSetupActivity asks for
        // the PIN (or online sign-in when the window has lapsed).
        sessionRole = intentRole;
        if (gatewayForTest == null && accountId != null
                && !accountId.isEmpty()) {
            if (!sessionAllowsShell(validateCurrentSession())) {
                startActivity(offlineSetupIntent());
                finish();
                return;
            }
            sessionCheckedInOnCreate = true;
            // Account-flag migration: devices enrolled before the
            // report flag became account-scoped hold only the legacy
            // device-global key. Direct shell entry (e.g. Report
            // cards from OfflineDataActivity) bypasses
            // OfflineSetupActivity, so restore the account key here
            // when provisioning is READY for this exact account;
            // a different account never inherits it.
            ProvisioningState provisioning = new ProvisioningState(this);
            if (com.mukuyujuniorschool.portal.reports.ReportFlags
                    .shouldEnableForEnrolledAccount(
                            provisioning.stage
                                    == ProvisioningState.Stage.READY,
                            provisioning.accountId, accountId)) {
                com.mukuyujuniorschool.portal.reports.ReportFlags
                        .enableAfterSuccessfulEnrolment(this, accountId);
            }
            if (role == null) {
                // Launcher omitted the role (not persisted): take it
                // from the validated session scope, never a default.
                try {
                    com.mukuyujuniorschool.portal.offlineauth
                            .OfflineAuthManager.CachedSession session =
                            offlineAuthManager().currentSessionOrNull();
                    if (session != null && session.roleName != null
                            && !session.roleName.trim().isEmpty()
                            && accountId.equals(session.accountId)) {
                        role = session.roleName.trim();
                        sessionRole = role;
                    }
                } catch (RuntimeException unreadable) {
                    role = null; // fail closed, no tabs
                }
            }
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

        // Saved Colour palette first, so every view below (and
        // the window bars) builds in the rethemed tokens.
        PortalPalette.ensureApplied(this);
        setContentView(buildShellChrome());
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

    /**
     * Shell chrome (header, sync banner, backdrop + content,
     * bottom bar) built from the live BrandTokens. Extracted so
     * a Colour palette change can rebuild it in place — header,
     * drawer, cards, buttons and background retheme immediately
     * without losing the route, selection or offline session.
     */
    private LinearLayout buildShellChrome() {
        getWindow().setStatusBarColor(BrandTokens.NAVY);
        getWindow().setNavigationBarColor(BrandTokens.NAVY);
        LinearLayout root = new LinearLayout(this);
        // targetSdk 35 draws edge-to-edge: pad by the system-bar
        // insets so the header never sits under the clock.
        PortalUi.applySystemBarInsets(root);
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
        // New offline system (2026-12-23): website has no bottom
        // bar, so offline has none either. Back is system back;
        // Sync/Updates/Downloads live in the drawer/header.
        bottomBar.setVisibility(View.GONE);
        return root;
    }

    /**
     * Apply a Colour palette live: persist it, rewrite the
     * themed tokens, rebuild the chrome and current route in
     * place. Route, selection, back stack and gateway survive;
     * only view colours change, exactly like the portal swapping
     * its CSS variables.
     */
    void applyPalette(PortalPalette palette) {
        palette.saveAndApply(this);
        if (backdrop != null) backdrop.stop();
        setContentView(buildShellChrome());
        buildBottomBar();
        selectRoute(selectedRouteKey, false);
        refreshSyncStatus();
        if (backdrop != null) {
            backdrop.setMotionEnabled(PortalUi.motionEnabled(this));
        }
    }

    /** Live session status for this shell's account/school/role. */
    private com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager
            offlineAuthManager() {
        return new com.mukuyujuniorschool.portal.offlineauth
                .OfflineAuthManager(
                new com.mukuyujuniorschool.portal.offlineauth
                        .SharedPreferencesOfflineAuthStorage(this),
                new com.mukuyujuniorschool.portal.offlineauth
                        .KeystoreOuterWrap(),
                new com.mukuyujuniorschool.portal.offlineauth
                        .AndroidAuthClock());
    }

    private com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager
            .SessionStatus validateCurrentSession() {
        return offlineAuthManager()
                .validateSession(accountId, schoolId, sessionRole);
    }

    /**
     * Foreground recheck: a session that expired, lapsed its
     * authorisation window or was signed out while the shell was
     * backgrounded must not resume onto already-rendered cached
     * data. Runs before any sync scheduling, status refresh or
     * watcher start in onResume; on failure the rendered content is
     * hidden and pending async loads invalidated before redirecting
     * to PIN setup (which itself routes to online sign-in when the
     * authorisation window has lapsed). Returns false when the
     * caller must stop (redirecting/finishing).
     */
    private boolean recheckSessionOnResume() {
        if (sessionGateRedirected || isFinishing()) return false;
        if (sessionCheckedInOnCreate) {
            sessionCheckedInOnCreate = false;
            return true;
        }
        boolean hasAccount = accountId != null && !accountId.isEmpty();
        if (!hasAccount || gatewayForTest != null) return true;
        com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager
                .SessionStatus status;
        try {
            status = validateCurrentSession();
        } catch (RuntimeException unreadable) {
            // Fail closed: an unreadable session store is not a
            // live session.
            status = com.mukuyujuniorschool.portal.offlineauth
                    .OfflineAuthManager.SessionStatus.CORRUPT;
        }
        if (!resumeRequiresSessionGate(true, false, status)) {
            return true;
        }
        sessionGateRedirected = true;
        loadToken++;
        if (connectivityWatcher != null) connectivityWatcher.stop();
        if (backdrop != null) backdrop.stop();
        // No data render on the way out: drop the rendered shell
        // before starting setup so nothing cached stays visible.
        setContentView(new FrameLayout(this));
        startActivity(offlineSetupIntent());
        finish();
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!recheckSessionOnResume()) return;
        // Never trust the launch-time connectivity snapshot: it went
        // stale (toast claimed offline setup needed internet while
        // the phone was online and already READY).
        online = isOnlineNow();
        // Foreground + online: send waiting changes now instead of
        // leaving them for the 30-minute periodic backstop.
        if (online) {
            com.mukuyujuniorschool.portal.sync.SyncScheduler
                    .scheduleSyncSoon(this);
            // Auto-update must also run when the app opens straight
            // into the native (offline) shell and never visits
            // MainActivity. UpdateManager coalesces in-flight checks
            // and reuses a recent successful check, so foregrounding
            // cannot burn GitHub quota or start duplicate installs.
            if (updateManager == null) updateManager = new UpdateManager(this);
            updateManager.autoUpdateIfAvailable();
        }
        if (syncStatusView != null) refreshSyncStatus();
        if (backdrop != null) {
            backdrop.setMotionEnabled(PortalUi.motionEnabled(this));
        }
        // Automatic online/offline switching while the shell is open:
        // debounced connectivity + API-health transitions update the
        // header pill/banner in place and auto-sync on reconnect,
        // preserving the current route, selection and unsaved input.
        if (connectivityWatcher == null) {
            connectivityWatcher =
                    new com.mukuyujuniorschool.portal.sync
                            .ConnectivityWatcher(this,
                                    this::onLinkTransition);
        }
        connectivityWatcher.start();
    }

    @Override
    protected void onPause() {
        if (connectivityWatcher != null) connectivityWatcher.stop();
        if (backdrop != null) backdrop.stop();
        super.onPause();
    }

    /**
     * Stable connectivity transition (already debounced + health-
     * checked by ConnectivityWatcher). The current screen is NOT
     * rebuilt: route, selection, scroll and any unsaved input survive
     * the switch; only the network pill, sync banner and (on the sync
     * centre itself) the diagnostics refresh. Reconnect schedules one
     * sync through the existing SyncScheduler/outbox path.
     */
    private void onLinkTransition(
            com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine
                    .Transition transition) {
        online = transition.to == com.mukuyujuniorschool.portal.sync
                .ConnectivityStateMachine.LinkState.ONLINE;
        updateNetworkPill();
        if (transition.syncNow()) {
            com.mukuyujuniorschool.portal.sync.SyncScheduler
                    .scheduleSyncSoon(this);
        }
        refreshSyncStatus();
        if (isSyncRoute(selectedRouteKey)) {
            selectRoute(selectedRouteKey, false);
        }
        showMessage(com.mukuyujuniorschool.portal.sync
                .ConnectivityStateMachine.userMessage(
                        transition.to == com.mukuyujuniorschool.portal.sync
                                .ConnectivityStateMachine.LinkState.ONLINE
                                ? com.mukuyujuniorschool.portal.sync
                                        .ConnectivityStateMachine
                                        .FailureKind.NONE
                                : transition.failure));
    }

    /** Repaint the retained header network pill for the live state. */
    private void updateNetworkPill() {
        if (headerNetworkPill == null) return;
        int colour = online ? BrandTokens.GOOD : BrandTokens.WARN;
        headerNetworkPill.setBackground(PortalUi.rounded(
                BrandTokens.withAlpha(colour, online ? 13 : 26),
                BrandTokens.withAlpha(colour, online ? 64 : 77),
                999, this));
        headerNetworkPill.setContentDescription(
                online ? "Network online" : "Offline");
        if (headerNetworkDot != null) {
            headerNetworkDot.setBackground(
                    PortalUi.rounded(colour, 0, 999, this));
        }
        if (headerNetworkLabel != null) {
            headerNetworkLabel.setText(online ? "Network" : "Offline");
            headerNetworkLabel.setTextColor(colour);
        }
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
        if (fullscreen) {
            setFullscreen(false);
            return;
        }
        if (!backStack.isEmpty()) {
            String previous = backStack.remove(backStack.size() - 1);
            selectRoute(previous, false);
            return;
        }
        if ("marks".equals(selectedRouteKey)
                && activeMarksSheet != null
                && activeMarksSheet.unsavedCount() > 0) {
            // Leaving the app would lose the in-memory draft:
            // confirm instead of discarding typed marks silently.
            int unsaved = activeMarksSheet.unsavedCount();
            new AlertDialog.Builder(this)
                    .setTitle("Unsaved marks")
                    .setMessage(unsaved + " unsaved change"
                            + (unsaved == 1 ? "" : "s")
                            + " on this sheet. Save the sheet first, "
                            + "or leave and lose them.")
                    .setNegativeButton("Stay", null)
                    .setPositiveButton("Leave without saving",
                            (dialog, which) -> super.onBackPressed())
                    .show();
            return;
        }
        super.onBackPressed();
    }

    private void setFullscreen(boolean enabled) {
        fullscreen = enabled;
        if (android.os.Build.VERSION.SDK_INT
                >= android.os.Build.VERSION_CODES.R) {
            android.view.WindowInsetsController controller =
                    getWindow().getInsetsController();
            if (controller != null) {
                if (enabled) {
                    controller.hide(android.view.WindowInsets
                            .Type.systemBars());
                    controller.setSystemBarsBehavior(
                            android.view.WindowInsetsController
                                    .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    controller.show(android.view.WindowInsets
                            .Type.systemBars());
                }
            }
        } else if (enabled) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            // No insets listener in this activity (unlike
            // MainActivity): keeping LAYOUT_FULLSCREEN /
            // LAYOUT_HIDE_NAVIGATION after exit would leave the
            // header/drawer drawn under the system bars.
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
        View root = findViewById(android.R.id.content);
        if (root != null) root.requestApplyInsets();
    }

    /** Visible for tests and provisioning wiring. */
    public String selectedRouteKey() { return selectedRouteKey; }

    public ShellSelection selection() { return selection; }

    public void selectTab(String routeKey, boolean pushBackStack) {
        selectRoute(routeKey, pushBackStack);
    }

    public void selectRoute(String routeKey, boolean pushBackStack) {
        if (routeKey == null) return;
        if ("updates".equals(routeKey)) {
            // Drawer tab, not a shell route: manual check /
            // download / install fallback for auto-update. Keep
            // the current route underneath so Back returns here.
            startActivity(new Intent(this,
                    com.mukuyujuniorschool.portal.UpdatesActivity.class));
            return;
        }
        if (!ShellRoutes.isInternalRoute(routeKey)) {
            ShellTabs.Tab tab = ShellTabs.byRouteKey(routeKey);
            if (tab == null || !tab.visibleFor(role)) return;
        }
        if (pushBackStack && !routeKey.equals(selectedRouteKey)) {
            backStack.add(selectedRouteKey);
        }
        if (ShellRoutes.MORE.equals(routeKey)
                && !ShellRoutes.MORE.equals(selectedRouteKey)) {
            drawerReturnRouteKey = selectedRouteKey;
        }
        selectedRouteKey = routeKey;
        loadToken++;
        if (backdrop != null) backdrop.setRoute(routeKey);
        if (headerTerm != null) headerTerm.setText(headerTermLabel());
        if (headerModule != null) {
            ShellTabs.Tab tab = ShellTabs.byRouteKey(
                    ShellRoutes.MORE.equals(routeKey)
                            ? drawerReturnRouteKey : routeKey);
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
            case "mail":
                return new ParityScreens(this).mailLog();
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
        // Notifications/Newsletters cards, teacher/admin note,
        // section tab bar, command card, period/scope card,
        // Textbooks banner, school mean by year, KPI tiles, awards,
        // mark-entry progress, then Performance, Data quality and
        // Interventions sections in one long page (space-y-6 = 24dp).
        // All values from the local Room replica.
        if (!dashboardScopeInitialized) {
            // Portal dashboard scope starts at All grades/All streams.
            selection.gradeId = null;
            selection.gradeLabel = "All grades";
            selection.streamId = null;
            selection.streamLabel = "All streams";
            dashboardScopeInitialized = true;
        }
        if (focusController == null) {
            focusController = new OverviewView.FocusController(this);
        }
        final LinearLayout column = pageColumn();
        column.addView(PortalUi.eyebrow(this, "SCHOOL OVERVIEW",
                BrandTokens.INFO));
        final TextView viewing = PortalUi.bodySemibold(this,
                "Viewing " + scopeLabel());
        viewing.setTextSize(12);
        viewing.setTextColor(BrandTokens.BRASS);
        viewing.setLetterSpacing(0.18f);
        PortalUi.topMargin(viewing, 4);
        column.addView(viewing);
        final TextView greeting = PortalUi.serifHeading(this,
                greetingWord() + ",", 30);
        PortalUi.topMargin(greeting, 4);
        column.addView(greeting);
        final TextView meta = PortalUi.muted(this, metaLine(null, null));
        PortalUi.topMargin(meta, 4);
        column.addView(meta);

        // Teacher workspace (portal: rounded-2xl, info/20 border).
        final TextView assignmentCount = new TextView(this);
        final LinearLayout assignmentLabels = new LinearLayout(this);
        assignmentLabels.setOrientation(LinearLayout.VERTICAL);
        if ("teacher".equals(role)) {
            LinearLayout workspaceCard = new LinearLayout(this);
            workspaceCard.setOrientation(LinearLayout.VERTICAL);
            workspaceCard.setBackground(PortalUi.rounded(
                    BrandTokens.CARD,
                    BrandTokens.withAlpha(BrandTokens.INFO, 51),
                    PortalUi.RADIUS_2XL, this));
            workspaceCard.setElevation(dp(3));
            workspaceCard.setPadding(dp(16), dp(16), dp(16), dp(16));
            PortalUi.topMargin(workspaceCard, 24);
            LinearLayout wsHeader = PortalUi.row(this);
            LinearLayout wsTexts = new LinearLayout(this);
            wsTexts.setOrientation(LinearLayout.VERTICAL);
            wsTexts.addView(PortalUi.eyebrow(this, "ROLE WORKSPACE",
                    BrandTokens.INFO));
            TextView wsTitle = PortalUi.serifHeading(this,
                    "Your teaching workspace", 24);
            PortalUi.topMargin(wsTitle, 4);
            wsTexts.addView(wsTitle);
            TextView wsSub = PortalUi.muted(this,
                    "Quick access for your assigned classes and "
                            + "learning areas. Your record visibility and "
                            + "permissions remain controlled by the "
                            + "school.");
            PortalUi.topMargin(wsSub, 4);
            wsTexts.addView(wsSub);
            wsHeader.addView(wsTexts, PortalUi.weighted());
            assignmentCount.setText("0 assignments");
            assignmentCount.setTextSize(12);
            assignmentCount.setTypeface(PortalUi.sans(this, 600));
            assignmentCount.setTextColor(BrandTokens.INFO);
            assignmentCount.setBackground(PortalUi.rounded(
                    BrandTokens.withAlpha(BrandTokens.INFO, 26), 0, 999,
                    this));
            assignmentCount.setPadding(dp(12), dp(6), dp(12), dp(6));
            wsHeader.addView(assignmentCount);
            workspaceCard.addView(wsHeader);
            PortalUi.topMargin(assignmentLabels, 12);
            TextView loading = PortalUi.muted(this,
                    "Loading assignments from this device…");
            assignmentLabels.addView(loading);
            workspaceCard.addView(assignmentLabels);
            LinearLayout wsButtons = new LinearLayout(this);
            wsButtons.setOrientation(LinearLayout.HORIZONTAL);
            PortalUi.topMargin(wsButtons, 12);
            Button openMarks = PortalUi.smallPrimaryButton(this,
                    "Open marks");
            openMarks.setTextSize(14);
            openMarks.setOnClickListener(
                    v -> selectRoute("marks", true));
            wsButtons.addView(openMarks);
            Button openTimetable = PortalUi.smallGhostButton(this,
                    "Open timetable");
            openTimetable.setTextSize(14);
            openTimetable.setOnClickListener(
                    v -> selectRoute("timetable", true));
            LinearLayout.LayoutParams ttParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            ttParams.leftMargin = dp(8);
            wsButtons.addView(openTimetable, ttParams);
            workspaceCard.addView(wsButtons);
            Button openAttendance = PortalUi.smallGhostButton(this,
                    "Open attendance & services");
            openAttendance.setTextSize(14);
            openAttendance.setOnClickListener(
                    v -> selectRoute("services", true));
            PortalUi.topMargin(openAttendance, 8);
            workspaceCard.addView(openAttendance);
            column.addView(workspaceCard);
        }

        // Communications cards (portal min-h-24, rounded-2xl, p-4):
        // side by side with unread pills, as online (2026-12-21
        // live tour), not stacked full-width.
        final TextView unreadChip = commsPill(BrandTokens.INFO,
                BrandTokens.INFO);
        final TextView newsChip = commsPill(BrandTokens.BRASS,
                BrandTokens.NAVY);
        LinearLayout commsRow = PortalUi.row(this);
        PortalUi.topMargin(commsRow, 24);
        LinearLayout notifCard = commsCard("Notifications",
                "In-app notices, parent messages and read receipts",
                unreadChip, BrandTokens.INFO, 0,
                () -> selectRoute("notifications", true));
        commsRow.addView(notifCard, PortalUi.weighted());
        LinearLayout newsCard = commsCard("Newsletters",
                "Publish class or school updates for parents and "
                        + "students",
                newsChip, BrandTokens.BRASS, 0,
                () -> selectRoute("newsletters", true));
        LinearLayout.LayoutParams newsParams = PortalUi.weighted();
        newsParams.leftMargin = dp(12);
        commsRow.addView(newsCard, newsParams);
        column.addView(commsRow);

        if ("teacher".equals(role) || "admin".equals(role)) {
            TextView note = PortalUi.muted(this,
                    "Overview result summaries use only marks your "
                            + "account is allowed to view. Teacher "
                            + "results follow your class/subject "
                            + "assignments and the Super Admin’s "
                            + "marks-view controls. If expected results "
                            + "are missing, ask the Super Admin to check "
                            + "your assignment and the selected year, "
                            + "term and CAT permissions.");
            note.setBackground(PortalUi.rounded(
                    BrandTokens.withAlpha(BrandTokens.INFO, 13),
                    BrandTokens.withAlpha(BrandTokens.INFO, 64),
                    PortalUi.RADIUS_XL, this));
            note.setPadding(dp(16), dp(12), dp(16), dp(12));
            PortalUi.topMargin(note, 24);
            column.addView(note);
        }

        final ScrollView pageScroll = scroll(column);
        final LinearLayout overviewSection = new LinearLayout(this);
        overviewSection.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout performanceSection = new LinearLayout(this);
        performanceSection.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout dataQualitySection = new LinearLayout(this);
        dataQualitySection.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout interventionsSection = new LinearLayout(this);
        interventionsSection.setOrientation(LinearLayout.VERTICAL);

        // Portal sticky section tab bar: rounded-xl, paper/95, p-8,
        // gap-8; tabs px-16 py-10 text-14 semibold, active navy/paper.
        // Sections anchor-scroll in the same long page, as online.
        // The four full labels do not fit a phone width side by side,
        // so each tab wraps its label and the bar scrolls sideways
        // (fillViewport keeps the bar full-width on wider screens)
        // instead of equal-weighting and clipping the labels.
        LinearLayout tabs = PortalUi.row(this);
        tabs.setBackground(PortalUi.rounded(BrandTokens.PAPER,
                BrandTokens.LINE, PortalUi.RADIUS_XL, this));
        tabs.setElevation(dp(1));
        tabs.setPadding(dp(8), dp(8), dp(8), dp(8));
        final Button[] tabButtons = new Button[4];
        final LinearLayout[] tabSections = new LinearLayout[]{
                overviewSection, performanceSection, dataQualitySection,
                interventionsSection};
        String[] tabLabels = new String[]{"Overview", "Performance",
                "Data quality", "Interventions"};
        final HorizontalScrollView tabsScroll =
                new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabsScroll.setFillViewport(true);
        tabsScroll.setContentDescription("Overview sections");
        PortalUi.topMargin(tabsScroll, 24);
        for (int i = 0; i < tabLabels.length; i++) {
            final int index = i;
            tabButtons[i] = segmentTab(tabLabels[i], i == 0, () -> {
                for (int j = 0; j < tabButtons.length; j++) {
                    styleSegmentTab(tabButtons[j], j == index);
                }
                // Keep the tapped tab fully visible in the bar.
                tabsScroll.smoothScrollTo(Math.max(0,
                        tabButtons[index].getLeft() - dp(8)), 0);
                scrollToSection(pageScroll, tabSections[index]);
            });
            LinearLayout.LayoutParams tabParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) tabParams.leftMargin = dp(8);
            tabs.addView(tabButtons[i], tabParams);
        }
        tabsScroll.addView(tabs, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        column.addView(tabsScroll);

        // Command card (portal dashboard-command-center).
        LinearLayout command = PortalUi.shadowCard(this);
        PortalUi.topMargin(command, 24);
        LinearLayout commandHeader = PortalUi.row(this);
        LinearLayout commandTexts = new LinearLayout(this);
        commandTexts.setOrientation(LinearLayout.VERTICAL);
        commandTexts.addView(PortalUi.eyebrow(this,
                "OVERVIEW WORKSPACE", BrandTokens.BRASS));
        TextView commandTitle = PortalUi.serifHeading(this,
                "Work faster with your school data", 24);
        // Match-parent so the heading wraps inside the weighted
        // column instead of clipping at the card edge (360dp).
        commandTexts.addView(commandTitle,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        java.text.SimpleDateFormat timeFormat =
                new java.text.SimpleDateFormat("HH:mm", Locale.UK);
        timeFormat.setTimeZone(
                java.util.TimeZone.getTimeZone("Africa/Nairobi"));
        final TextView commandSub = PortalUi.muted(this,
                "Last refreshed "
                        + timeFormat.format(new java.util.Date())
                        + " · Press / to search or R to refresh.");
        PortalUi.topMargin(commandSub, 4);
        commandTexts.addView(commandSub,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        commandHeader.addView(commandTexts, PortalUi.weighted());
        final LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setVisibility(View.GONE);
        final Button toolsToggle = PortalUi.smallGhostButton(this,
                "Show tools");
        toolsToggle.setTextSize(12);
        toolsToggle.setBackground(PortalUi.rounded(0, BrandTokens.LINE,
                999, this));
        toolsToggle.setPadding(dp(12), dp(8), dp(12), dp(8));
        // baseButton defaults to MATCH_PARENT; in the header row
        // that starves the weighted title column and clips it.
        toolsToggle.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        toolsToggle.setOnClickListener(v -> {
            boolean show = tools.getVisibility() != View.VISIBLE;
            tools.setVisibility(show ? View.VISIBLE : View.GONE);
            toolsToggle.setText(show ? "Hide tools" : "Show tools");
        });
        commandHeader.addView(toolsToggle);
        command.addView(commandHeader);
        command.addView(tools);
        column.addView(command);
        column.addView(overviewSection);
        focusController.bindCommandTools(tools, () -> {
            online = isOnlineNow();
            java.text.SimpleDateFormat refreshFormat =
                    new java.text.SimpleDateFormat("HH:mm", Locale.UK);
            refreshFormat.setTimeZone(
                    java.util.TimeZone.getTimeZone("Africa/Nairobi"));
            commandSub.setText("Last refreshed "
                    + refreshFormat.format(new java.util.Date())
                    + " · Press / to search or R to refresh.");
            if (overviewReload != null) overviewReload.run();
            refreshSyncStatus();
        });

        // Period / scope card (portal dashboard-summary).
        LinearLayout period = new LinearLayout(this);
        period.setOrientation(LinearLayout.VERTICAL);
        period.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.withAlpha(BrandTokens.INFO, 51),
                PortalUi.RADIUS_2XL, this));
        period.setElevation(dp(3));
        period.setPadding(dp(16), dp(16), dp(16), dp(16));
        PortalUi.topMargin(period, 24);
        period.addView(PortalUi.eyebrow(this,
                "ACADEMIC PERIOD AND CLASS SCOPE", BrandTokens.INFO));
        TextView periodTitle = PortalUi.serifHeading(this,
                "Choose year, term, grade and stream", 24);
        PortalUi.topMargin(periodTitle, 4);
        period.addView(periodTitle);
        TextView periodSub = PortalUi.muted(this,
                "Results, rankings, learner lists and mark completion "
                        + "update to this selection. Past-year learners "
                        + "are shown in the class and stream they had in "
                        + "that year.");
        PortalUi.topMargin(periodSub, 4);
        period.addView(periodSub);
        final TextView periodLine = PortalUi.muted(this,
                "Closing not set · Opening not set");
        periodLine.setTextSize(12);
        PortalUi.topMargin(periodLine, 16);
        period.addView(periodLine);
        // Portal scope selects (year/term/grade/stream) with
        // All grades / All streams, shared selection state.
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
                            viewing.setText("Viewing " + scopeLabel());
                            if (overviewReload != null) {
                                overviewReload.run();
                            }
                        }
                    }, true,
                    ShellSelectionView.Field.YEAR,
                    ShellSelectionView.Field.TERM,
                    ShellSelectionView.Field.GRADE,
                    ShellSelectionView.Field.STREAM);
            period.addView(scopePicker);
        }
        overviewSection.addView(period);

        // Textbooks banner (teacher/admin, as online).
        if ("teacher".equals(role) || "super_admin".equals(role)
                || "admin".equals(role)) {
            LinearLayout banner = new LinearLayout(this);
            banner.setOrientation(LinearLayout.VERTICAL);
            banner.setBackground(PortalUi.rounded(BrandTokens.CARD,
                    BrandTokens.withAlpha(BrandTokens.INFO, 51),
                    PortalUi.RADIUS_2XL, this));
            banner.setElevation(dp(3));
            banner.setPadding(dp(16), dp(16), dp(16), dp(16));
            PortalUi.topMargin(banner, 24);
            LinearLayout bannerRow = PortalUi.row(this);
            TextView tile = new TextView(this);
            tile.setText("▦");
            tile.setTextSize(20);
            tile.setTextColor(BrandTokens.PAPER);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(PortalUi.rounded(BrandTokens.NAVY, 0,
                    PortalUi.RADIUS_XL, this));
            bannerRow.addView(tile,
                    new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout bannerText = new LinearLayout(this);
            bannerText.setOrientation(LinearLayout.VERTICAL);
            bannerText.setPadding(dp(16), 0, 0, 0);
            bannerText.addView(PortalUi.cardTitle(this, "Textbooks"));
            TextView bannerSub = PortalUi.muted(this,
                    "Share one textbook with several learners at once, "
                            + "then review shared copies, due dates and "
                            + "every current assignment.");
            PortalUi.topMargin(bannerSub, 4);
            bannerText.addView(bannerSub);
            bannerRow.addView(bannerText, PortalUi.weighted());
            TextView arrow = PortalUi.bodySemibold(this, "→");
            arrow.setTextColor(BrandTokens.INFO);
            arrow.setTextSize(20);
            bannerRow.addView(arrow);
            banner.addView(bannerRow);
            banner.setContentDescription(
                    "Open textbooks to assign books to learners");
            banner.setOnClickListener(
                    v -> selectRoute("textbooks", true));
            overviewSection.addView(banner);
        }

        // School mean by year, then KPI tiles (portal order).
        final LinearLayout meanByYear = new LinearLayout(this);
        meanByYear.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(meanByYear, 24);
        overviewSection.addView(meanByYear);
        LinearLayout kpiRow1 = PortalUi.row(this);
        PortalUi.topMargin(kpiRow1, 24);
        final KpiTile learnerTile = kpiTile(kpiRow1,
                "Learners in selected scope", true);
        final KpiTile meanTile = kpiTile(kpiRow1, "School mean", false);
        overviewSection.addView(kpiRow1);
        LinearLayout kpiRow2 = PortalUi.row(this);
        PortalUi.topMargin(kpiRow2, 12);
        final KpiTile topClassTile = kpiTile(kpiRow2, "Top class", true);
        final KpiTile topStreamTile = kpiTile(kpiRow2, "Top stream",
                false);
        overviewSection.addView(kpiRow2);

        // Awards (plain card) + mark-entry progress (shadow card).
        final LinearLayout awards = PortalUi.card(this);
        PortalUi.topMargin(awards, 24);
        overviewSection.addView(awards);
        final LinearLayout markEntry = PortalUi.card(this,
                PortalUi.RADIUS_MD, true);
        PortalUi.topMargin(markEntry, 24);
        overviewSection.addView(markEntry);

        column.addView(performanceSection);
        column.addView(dataQualitySection);
        column.addView(interventionsSection);

        // Never blank: every section and KPI tile shows a loading
        // state synchronously, before the async Room load below
        // returns (and the gateway==null path replaces it with an
        // inline error + Retry). Cached KPIs for this exact scope
        // show immediately while fresh figures load.
        OverviewView.renderLoading(this, awards, markEntry,
                performanceSection, dataQualitySection,
                interventionsSection);
        OverviewView.renderMeanByYearPlaceholder(this, meanByYear,
                "Loading overview figures from this device\u2026");
        final KpiTile[] kpiTiles = new KpiTile[]{learnerTile, meanTile,
                topClassTile, topStreamTile};
        applyCachedKpis(kpiTiles);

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
                // Scope may have just changed: never leave the
                // previous scope's KPIs up unlabelled while loading.
                if (!applyCachedKpis(kpiTiles)) {
                    for (KpiTile tile : kpiTiles) {
                        tile.value.setText("\u2014");
                        tile.hint.setText(
                                "Loading from this device\u2026");
                    }
                }
                OverviewAnalytics.Scope scope =
                        new OverviewAnalytics.Scope();
                scope.yearId = selection.yearId;
                scope.termId = selection.termId;
                scope.gradeId = selection.gradeId;
                scope.streamId = selection.streamId;
                scope.interventionGradeId = interventionGradeChosen
                        ? interventionGradeId : selection.gradeId;
                scope.interventionActiveOnly = interventionActiveOnly;
                scope.isAdmin = "super_admin".equals(role)
                        || "admin".equals(role);
                scope.myStaffId = accountId;
                final String effectiveInterventionGrade =
                        scope.interventionGradeId;
                overviewController.load(scope,
                        new OverviewController.Callback() {
                            @Override public void onResult(
                                    OverviewAnalytics.Result result) {
                                if (dashboardToken != loadToken) return;
                                learnerTile.value.setText(
                                        Integer.toString(
                                                result.learnerCount));
                                learnerTile.hint.setText(
                                        result.learnersHint);
                                meanTile.value.setText(
                                        OverviewAnalytics.fmt(
                                                result.schoolMean));
                                meanTile.hint.setText(
                                        result.schoolMeanHint);
                                topClassTile.value.setText(
                                        result.topClassLabel == null
                                                ? "—"
                                                : result.topClassLabel);
                                topClassTile.hint.setText(
                                        result.topClassHint);
                                topStreamTile.value.setText(
                                        result.topStreamLabel == null
                                                ? "—"
                                                : result.topStreamLabel);
                                topStreamTile.hint.setText(
                                        result.topStreamHint);
                                cacheKpis(kpiTiles);
                                if (result.periodLine != null) {
                                    periodLine.setText(result.periodLine);
                                }
                                assignmentCount.setText(
                                        result.teacherAssignmentLabels
                                                .size()
                                                + (result
                                                        .teacherAssignmentLabels
                                                        .size() == 1
                                                        ? " assignment"
                                                        : " assignments"));
                                assignmentLabels.removeAllViews();
                                if (result.teacherAssignmentLabels
                                        .isEmpty()) {
                                    TextView none = PortalUi.muted(
                                            NativeShellActivity.this,
                                            "No class or subject "
                                                    + "assignment is "
                                                    + "currently linked to "
                                                    + "this account. Ask a "
                                                    + "school administrator "
                                                    + "to check your staff "
                                                    + "assignment before "
                                                    + "entering marks.");
                                    none.setBackground(PortalUi.rounded(
                                            BrandTokens.withAlpha(
                                                    BrandTokens.WARN, 13),
                                            BrandTokens.withAlpha(
                                                    BrandTokens.WARN, 51),
                                            PortalUi.RADIUS_XL,
                                            NativeShellActivity.this));
                                    none.setPadding(dp(12), dp(12),
                                            dp(12), dp(12));
                                    assignmentLabels.addView(none);
                                } else {
                                    for (String label : result
                                            .teacherAssignmentLabels) {
                                        TextView chip =
                                                PortalUi.bodySemibold(
                                                        NativeShellActivity.this,
                                                        label);
                                        chip.setBackground(
                                                PortalUi.rounded(
                                                        BrandTokens.CARD,
                                                        BrandTokens.LINE,
                                                        PortalUi.RADIUS_XL,
                                                        NativeShellActivity.this));
                                        chip.setPadding(dp(12), dp(8),
                                                dp(12), dp(8));
                                        PortalUi.topMargin(chip, 8);
                                        assignmentLabels.addView(chip);
                                    }
                                }
                                OverviewView.renderMeanByYear(
                                        NativeShellActivity.this,
                                        meanByYear, result);
                                OverviewView.renderSections(
                                        NativeShellActivity.this, awards,
                                        markEntry, performanceSection,
                                        dataQualitySection,
                                        interventionsSection, result,
                                        effectiveInterventionGrade,
                                        interventionActiveOnly,
                                        focusController,
                                        new OverviewView.Listener() {
                                            @Override public void
                                                    onInterventionScopeChanged(
                                                            String gradeId,
                                                            boolean activeOnly) {
                                                interventionGradeChosen =
                                                        true;
                                                interventionGradeId =
                                                        gradeId;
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

                                            @Override public void
                                                    scrollToSection(
                                                            String section) {
                                                if ("quality".equals(
                                                        section)) {
                                                    styleSegmentTab(
                                                            tabButtons[2],
                                                            true);
                                                    styleSegmentTab(
                                                            tabButtons[1],
                                                            false);
                                                    NativeShellActivity.this
                                                            .scrollToSection(
                                                                    pageScroll,
                                                                    dataQualitySection);
                                                } else {
                                                    styleSegmentTab(
                                                            tabButtons[1],
                                                            true);
                                                    styleSegmentTab(
                                                            tabButtons[2],
                                                            false);
                                                    NativeShellActivity.this
                                                            .scrollToSection(
                                                                    pageScroll,
                                                                    performanceSection);
                                                }
                                            }
                                        });
                            }

                            @Override public void onError(String message) {
                                if (dashboardToken != loadToken) return;
                                // Keep last loaded KPIs for this scope
                                // if we have them; otherwise say so in
                                // every tile instead of blanking them.
                                if (!applyCachedKpis(kpiTiles)) {
                                    for (KpiTile tile : kpiTiles) {
                                        tile.value.setText("\u2014");
                                        tile.hint.setText(
                                                "Unavailable \u00b7 "
                                                        + "tap Retry below");
                                    }
                                }
                                OverviewView
                                        .renderMeanByYearPlaceholder(
                                                NativeShellActivity.this,
                                                meanByYear,
                                                "Unavailable until "
                                                        + "overview figures "
                                                        + "load.");
                                assignmentLabels.removeAllViews();
                                assignmentLabels.addView(PortalUi.muted(
                                        NativeShellActivity.this,
                                        "Assignments could not be loaded "
                                                + "from this device."));
                                OverviewView.renderError(
                                        NativeShellActivity.this, awards,
                                        markEntry, performanceSection,
                                        dataQualitySection,
                                        interventionsSection, message,
                                        () -> {
                                            OverviewView.renderLoading(
                                                    NativeShellActivity.this,
                                                    awards, markEntry,
                                                    performanceSection,
                                                    dataQualitySection,
                                                    interventionsSection);
                                            if (overviewReload != null) {
                                                overviewReload.run();
                                            }
                                        });
                            }
                        });
            };
        }

        if (gateway == null) {
            // No enrolled account/gateway: figures can never load, so
            // replace the loading placeholders with an inline error
            // and Retry (rebuilding Overview re-checks enrolment)
            // instead of returning blank white cards and empty tiles.
            String setupMessage = "Offline mode is not set up on this "
                    + "device yet. Sign in online and finish offline "
                    + "setup before relying on this app without "
                    + "internet.";
            commandSub.setText(setupMessage);
            if (!applyCachedKpis(kpiTiles)) {
                for (KpiTile tile : kpiTiles) {
                    tile.value.setText("\u2014");
                    tile.hint.setText("Offline setup needed");
                }
            }
            OverviewView.renderMeanByYearPlaceholder(this, meanByYear,
                    "Unavailable until offline setup is finished.");
            OverviewView.renderError(this, awards, markEntry,
                    performanceSection, dataQualitySection,
                    interventionsSection, setupMessage,
                    () -> selectRoute("home", false));
            return pageScroll;
        }
        final int token = loadToken;
        gateway.loadDashboard(new ShellCallback<ShellDataGateway.DashboardData>() {
            @Override public void onResult(ShellDataGateway.DashboardData data) {
                if (token != loadToken) return;
                if (data.fullName != null
                        && !data.fullName.trim().isEmpty()) {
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
            }
        });
        if (overviewReload != null) overviewReload.run();
        return pageScroll;
    }

    private TextView commsPill(int tint, int textColour) {
        TextView pill = new TextView(this);
        pill.setText("0 unread");
        pill.setTextSize(14);
        pill.setTypeface(PortalUi.sans(this, 700));
        pill.setTextColor(textColour);
        pill.setBackground(PortalUi.rounded(
                BrandTokens.withAlpha(tint, 26), 0, 999, this));
        pill.setPadding(dp(12), dp(4), dp(12), dp(4));
        return pill;
    }

    private LinearLayout commsCard(String title, String subtitle,
            TextView pill, int tint, int topMarginDp,
            final Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.withAlpha(tint, 51), PortalUi.RADIUS_2XL,
                this));
        card.setElevation(dp(3));
        card.setMinimumHeight(dp(96));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        PortalUi.topMargin(card, topMarginDp);
        TextView cardTitle = PortalUi.cardTitle(this, title);
        // Half-width comms cards at 360dp: 20sp serif wraps
        // "Notifications" mid-word; 17sp keeps it on one line.
        cardTitle.setTextSize(17);
        cardTitle.setSingleLine(true);
        card.addView(cardTitle);
        TextView body = PortalUi.muted(this, subtitle);
        PortalUi.topMargin(body, 4);
        card.addView(body);
        LinearLayout.LayoutParams pillParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        pillParams.topMargin = dp(12);
        card.addView(pill, pillParams);
        card.setOnClickListener(view -> action.run());
        return card;
    }

    private static final class KpiTile {
        TextView value;
        TextView hint;
    }

    private void scrollToSection(final ScrollView scroll, final View section) {
        scroll.post(() -> scroll.smoothScrollTo(0, section.getTop()));
    }

    private KpiTile kpiTile(LinearLayout row, String label,
                            boolean first) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, this));
        tile.setElevation(dp(3));
        tile.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView labelView = PortalUi.muted(this, label);
        labelView.setTextSize(12);
        labelView.setTypeface(PortalUi.sans(this, 600));
        tile.addView(labelView);
        KpiTile out = new KpiTile();
        out.value = PortalUi.serifHeading(this, "\u2014", 30);
        PortalUi.topMargin(out.value, 8);
        tile.addView(out.value);
        out.hint = PortalUi.muted(this,
                "Loading from this device\u2026");
        out.hint.setTextSize(12);
        PortalUi.topMargin(out.hint, 4);
        tile.addView(out.hint);
        LinearLayout.LayoutParams params = PortalUi.weighted();
        if (first) params.rightMargin = dp(12);
        row.addView(tile, params);
        return out;
    }

    private String kpiScopeKey() {
        return selection.yearId + "|" + selection.termId + "|"
                + selection.gradeId + "|" + selection.streamId;
    }

    /** Show session-cached KPIs when they match the current scope. */
    private boolean applyCachedKpis(KpiTile[] tiles) {
        if (cachedKpiScope == null
                || !cachedKpiScope.equals(kpiScopeKey())) {
            return false;
        }
        for (int i = 0; i < tiles.length && i < cachedKpiValues.length;
                i++) {
            if (cachedKpiValues[i] != null) {
                tiles[i].value.setText(cachedKpiValues[i]);
            }
            if (cachedKpiHints[i] != null) {
                tiles[i].hint.setText(cachedKpiHints[i]);
            }
        }
        return true;
    }

    private void cacheKpis(KpiTile[] tiles) {
        cachedKpiScope = kpiScopeKey();
        for (int i = 0; i < tiles.length && i < cachedKpiValues.length;
                i++) {
            cachedKpiValues[i] =
                    String.valueOf(tiles[i].value.getText());
            cachedKpiHints[i] =
                    String.valueOf(tiles[i].hint.getText());
        }
    }

    private Button segmentTab(String label, boolean selected,
            final Runnable action) {
        Button tab = new Button(this);
        tab.setText(label);
        tab.setAllCaps(false);
        tab.setTextSize(14);
        tab.setTypeface(PortalUi.sans(this, 600));
        // maxLines, not setSingleLine: same one-line tab, and the
        // label stays drawable (setSingleLine hid it in renders).
        // Full label, never ellipsised/clipped: callers size the tab
        // wrap-content inside a horizontally scrolling bar.
        tab.setMaxLines(1);
        tab.setEllipsize(null);
        tab.setMinWidth(0);
        tab.setMinimumWidth(0);
        tab.setMinHeight(dp(40));
        tab.setElevation(0);
        tab.setStateListAnimator(null);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            tab.setBackgroundTintList(null);
        }
        tab.setPadding(dp(16), dp(10), dp(16), dp(10));
        styleSegmentTab(tab, selected);
        if (action != null) tab.setOnClickListener(view -> action.run());
        return tab;
    }

    private void styleSegmentTab(Button tab, boolean selected) {
        tab.setTextColor(selected ? BrandTokens.PAPER : BrandTokens.NAVY);
        tab.setBackground(PortalUi.rounded(
                selected ? BrandTokens.NAVY : BrandTokens.PAPER, 0, 999,
                this));
        tab.setContentDescription(tab.getText()
                + (selected ? ", selected" : ""));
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
                : "admin".equals(role) ? "Admin"
                : "teacher".equals(role) ? "Teacher"
                : "parent".equals(role) ? "Parent"
                : "student".equals(role) ? "Learner" : "Signed in";
        return format.format(new java.util.Date()) + " \u00b7 " + roleLabel
                + " \u00b7 " + (schoolName == null || schoolName.trim().isEmpty()
                        ? "Mukuyu Junior Secondary School"
                        : schoolName.trim());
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
        // Colour palette entry mirrors the header Colour pill:
        // same dialog, current palette named on the button.
        displayCard.addView(actionButton("Colour palette: "
                + PortalPalette.current().label + " (tap to change)",
                () -> showQuickDisplay()));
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
        final TextView status = bodyText("Choose year, term, exam, "
                + "grade, stream and subject to load the marks sheet.");
        final MarksEntryView sheet = new MarksEntryView(this);
        activeMarksSheet = sheet;
        // Nothing is loaded yet: no sheet is bound until the first
        // load lands (see loadMarksSheet).
        activeMarksKey = null;
        loadedMarksSelection = null;
        sheet.setDirtyListener(() -> stashMarksDraft(sheet));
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
                // Live portal filter row order (2026-12-21 tour):
                // year / term / exam / grade / stream / subject.
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
                ShellSelectionView.Field.EXAM, ShellSelectionView.Field.GRADE,
                ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.SUBJECT);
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
                if (!marksSheetBoundToSelection(sheet)) return;
                status.setText("Saving on this device…");
                // entries() submits dirty rows only; untouched rows
                // are unchanged too and must be in the total.
                final int untouched = sheet.unchangedCount();
                final String savedKey = marksDraftKeyFor(
                        loadedMarksSelection);
                gateway.saveMarks(loadedMarksSelection.copy(), entries,
                        new ShellCallback<MarksRepository.SaveResult>() {
                            @Override public void onResult(
                                    MarksRepository.SaveResult result) {
                                boolean changed = MarksEntryView
                                        .saveHasChanges(result.saved,
                                                result.cleared);
                                String resultText = MarksEntryView
                                        .saveStatusText(result.saved,
                                                result.cleared,
                                                result.unchanged + untouched,
                                                isOnlineNow());
                                status.setText(resultText);
                                // A no-change save queued nothing:
                                // do not schedule or claim a sync.
                                if (changed && isOnlineNow()) com.mukuyujuniorschool.portal.sync.SyncScheduler.scheduleSyncSoon(NativeShellActivity.this);
                                refreshSyncStatus();
                                // Scores are saved: drop their draft
                                // (remarks draft, if any, stays) --
                                // only this sheet's draft; a draft
                                // typed for another sheet meanwhile
                                // must survive.
                                if (savedKey.equals(marksDraftKey)
                                        && marksDraftScores != null) {
                                    marksDraftScores = null;
                                    if (marksDraftRemarks == null
                                            || marksDraftRemarks.isEmpty()) {
                                        marksDraftKey = null;
                                    }
                                }
                                // Preserve the result across the
                                // reload: loadMarksSheet used to
                                // overwrite it with Loading/learners.
                                // If the picker moved on during the
                                // save, its own reload is already
                                // running; do not restart it or
                                // label the new sheet with this
                                // sheet's result.
                                if (savedKey.equals(
                                        marksDraftKeyFor(selection))) {
                                    loadMarksSheet(loadToken, status,
                                            sheet, resultText);
                                }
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
                if (!marksSheetBoundToSelection(sheet)) return;
                status.setText("Saving remarks on this device…");
                final String savedKey = marksDraftKeyFor(
                        loadedMarksSelection);
                gateway.saveRemarks(loadedMarksSelection.copy(), remarks,
                        new ShellCallback<MarksRepository.RemarkResult>() {
                            @Override public void onResult(
                                    MarksRepository.RemarkResult result) {
                                boolean changed = MarksEntryView
                                        .saveHasChanges(result.saved,
                                                result.cleared);
                                status.setText(changed
                                        ? "Remarks saved on this device: "
                                                + result.saved + " changed, "
                                                + result.cleared + " cleared, "
                                                + result.unchanged
                                                + " unchanged. "
                                                + (isOnlineNow()
                                                        ? "Syncing automatically now."
                                                        : "Waiting to sync until you are online.")
                                        : "No remark changes to save: "
                                                + result.unchanged
                                                + " unchanged. Nothing was "
                                                + "queued to sync.");
                                // Same as marks: a changed save while
                                // online syncs now, not whenever the
                                // next periodic sync happens to run.
                                if (changed && isOnlineNow()) com.mukuyujuniorschool.portal.sync.SyncScheduler.scheduleSyncSoon(NativeShellActivity.this);
                                refreshSyncStatus();
                                if (savedKey.equals(marksDraftKey)
                                        && marksDraftRemarks != null) {
                                    marksDraftRemarks = null;
                                    if (marksDraftScores == null
                                            || marksDraftScores.isEmpty()) {
                                        marksDraftKey = null;
                                    }
                                }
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
            if (!marksSheetBoundToSelection(sheet)) return;
            final ShellSelection boundSelection =
                    loadedMarksSelection.copy();
            gateway.loadPreviousCat(boundSelection,
                    new ShellCallback<ShellDataGateway.PreviousCat>() {
                        @Override public void onResult(
                                ShellDataGateway.PreviousCat previous) {
                            // The sheet may have reloaded for a
                            // different selection meanwhile; never
                            // fill its blanks from this sheet's
                            // previous CAT.
                            if (loadedMarksSelection == null
                                    || !loadedMarksSelection
                                            .sameMarksScope(
                                                    boundSelection)) {
                                return;
                            }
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
            if (!marksSheetBoundToSelection(sheet)) return;
            final ShellSelection boundSelection =
                    loadedMarksSelection.copy();
            gateway.loadMerit(boundSelection,
                    new ShellCallback<List<MarksCalculator.LearnerResult>>() {
                        @Override public void onResult(
                                List<MarksCalculator.LearnerResult> merit) {
                            if (loadedMarksSelection == null
                                    || !loadedMarksSelection
                                            .sameMarksScope(
                                                    boundSelection)) {
                                return;
                            }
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
        if (lastMarksRows == null || lastMarksRows.isEmpty()
                || loadedMarksSelection == null) {
            showMessage("Load a marks sheet first.");
            return;
        }
        if (!loadedMarksSelection.sameMarksScope(selection)) {
            showMessage("The selection changed and the marks sheet "
                    + "is reloading. Wait for it to load, then "
                    + "download again.");
            return;
        }
        final java.util.List<com.mukuyujuniorschool.portal.structured
                .ClassSheetRow> rows = lastMarksRows;
        // Title from the sheet the rows belong to, never from a
        // picker selection that has already moved on.
        final String title = loadedMarksSelection.marksTitle();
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
        loadMarksSheet(token, status, sheet, null);
    }

    /**
     * @param preservedStatus a just-finished save result that the
     *        reload must not erase; it stays in front of the
     *        learners summary instead of being overwritten by
     *        Loading/learners text.
     */
    private void loadMarksSheet(final int token, final TextView status,
                                final MarksEntryView sheet,
                                final String preservedStatus) {
        if (!selection.completeForMarks()) {
            String choose = "Choose "
                    + joinMissing(selection.missingForMarks())
                    + " to load the marks sheet.";
            status.setText(preservedStatus == null ? choose
                    : preservedStatus + " " + choose);
            return;
        }
        final int request = ++loadToken;
        final ShellSelection requested = selection.copy();
        final String requestedKey = marksDraftKeyFor(requested);
        // Stash the outgoing sheet's typed cells under ITS key
        // before a different sheet replaces it. activeMarksKey
        // still names the loaded sheet here; it is only
        // re-pointed when the new sheet actually lands below.
        // Same-sheet reloads (after save) and the first load must
        // not stash: the former would resurrect the just-saved
        // draft, the latter would clear the draft about to be
        // restored onto the sheet.
        if (activeMarksKey != null
                && !activeMarksKey.equals(requestedKey)) {
            stashMarksDraft(sheet);
        }
        if (preservedStatus == null) {
            status.setText("Loading marks from this device…");
        }
        gateway.loadMarksSheet(requested,
                new ShellCallback<ShellDataGateway.MarksSheet>() {
                    @Override public void onResult(ShellDataGateway.MarksSheet data) {
                        if (request != loadToken) return;
                        lastMarksRows = data.rows;
                        loadedMarksSelection = requested.copy();
                        activeMarksKey = requestedKey;
                        sheet.showSheet(requested.marksTitle(),
                                data.rows, data.bands);
                        final boolean hasDraft = marksDraftKey != null
                                && marksDraftKey.equals(requestedKey);
                        if (hasDraft) {
                            sheet.applyDraft(marksDraftScores, null,
                                    marksDraftMaximum);
                        }
                        gateway.loadRemarks(requested.copy(),
                                new ShellCallback<java.util.Map<String, String>>() {
                                    @Override public void onResult(
                                            java.util.Map<String, String> remarks) {
                                        if (request != loadToken) return;
                                        sheet.showRemarks(remarks);
                                        if (hasDraft) {
                                            int restored = sheet.applyDraft(
                                                    marksDraftScores,
                                                    marksDraftRemarks,
                                                    marksDraftMaximum);
                                            if (restored > 0) {
                                                status.setText(status.getText()
                                                        + " Unsaved draft restored ("
                                                        + restored
                                                        + " change"
                                                        + (restored == 1
                                                                ? "" : "s")
                                                        + ") \u2014 save to keep it.");
                                            }
                                        }
                                    }
                                });
                        String learners = data.rows.isEmpty()
                                ? "No learners in this class on this device yet."
                                : data.rows.size() + " learners. Blank means missing, "
                                        + "never zero.";
                        status.setText(preservedStatus == null ? learners
                                : preservedStatus + " " + learners);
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
                "Separate from end-of-term attendance notes. "
                        + "Individual daily records stay staff-only. "
                        + "Daily register from records on this device; "
                        + "it works without internet and syncs later.");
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
                        + (data.status == null ? ""
                                : "\nPending " + data.status.pending
                                        + " \u00b7 Failed " + data.status.failed
                                        + " \u00b7 Conflicts "
                                        + data.status.conflicts
                                        + " \u00b7 Blocked "
                                        + data.status.blocked
                                        + (data.status.lastAttemptAt == null
                                                ? ""
                                                : "\nLast attempt "
                                                        + data.status
                                                                .lastAttemptAt))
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
     * px-16 py-12 (lg px-32), hamburger size-10 rounded-lg with a
     * Lucide Menu icon, term truncate text-base muted, network pill
     * h-8 px-2 text-[11px] with 8dp dot + label, h-10 rounded-full
     * px-3 text-xs pills (16dp Lucide icons, brass-soft count badge
     * px-2 py-0.5 always shown) with labels hidden below the portal
     * sm breakpoint (640dp) — icon-only on phone width, where a
     * second row carries Offline copy, the module label and
     * Display so no portal header control is missing on phone.
     */
    private View brandHeader() {
        float widthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        // Portal top bar: full labels at/above the sm breakpoint,
        // icon-only pills below it (headerPill). Forcing the 1024dp
        // desktop bar into a horizontal scroller on a phone hid
        // Notifications/Newsletters/Colour/Display off-screen and
        // read as clipping (Ian, 2026-12-21); the portal itself
        // collapses the labels, so the native bar does the same and
        // every control stays visible at 360dp.
        boolean wide = widthDp >= 640f;
        boolean compactNetwork = widthDp < 412f;
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(BrandTokens.CARD);
        int padX = wide ? 32 : 12;
        header.setPadding(dp(padX), dp(12), dp(padX), dp(12));
        LinearLayout menu = PortalUi.row(this);
        menu.setGravity(Gravity.CENTER);
        menu.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_LG, this));
        menu.setElevation(dp(1));
        menu.setClickable(true);
        menu.setFocusable(true);
        menu.setContentDescription("Open main navigation");
        menu.addView(PortalUi.icon(this, "menu", BrandTokens.NAVY, 24));
        menu.setOnClickListener(view -> selectRoute(ShellRoutes.MORE, true));
        header.addView(menu, new LinearLayout.LayoutParams(dp(40), dp(40)));
        headerTerm = new TextView(this);
        headerTerm.setText(headerTermLabel());
        headerTerm.setTextColor(BrandTokens.MUTED);
        headerTerm.setTextSize(wide ? 16 : 14);
        headerTerm.setTypeface(PortalUi.sans(this, 400));
        headerTerm.setSingleLine(true);
        headerTerm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams termParams = PortalUi.weighted();
        termParams.leftMargin = dp(8);
        header.addView(headerTerm, termParams);
        // Portal NetworkStatusIndicator: h-8, px-2, gap-1.5, 11px
        // semibold, 8dp dot, good/25 border + good/5 bg online,
        // warn/30 + warn/10 offline. Label always shown.
        LinearLayout network = PortalUi.row(this);
        headerNetworkPill = network;
        network.setGravity(Gravity.CENTER);
        network.setBackground(PortalUi.rounded(
                BrandTokens.withAlpha(online ? BrandTokens.GOOD
                        : BrandTokens.WARN, online ? 13 : 26),
                BrandTokens.withAlpha(online ? BrandTokens.GOOD
                        : BrandTokens.WARN, online ? 64 : 77),
                999, this));
        network.setPadding(dp(compactNetwork ? 6 : 8), 0,
                dp(compactNetwork ? 6 : 8), 0);
        network.setContentDescription(online ? "Network online"
                : "Offline");
        View dot = new View(this);
        headerNetworkDot = dot;
        dot.setBackground(PortalUi.rounded(
                online ? BrandTokens.GOOD : BrandTokens.WARN, 0, 999, this));
        network.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        if (!compactNetwork) {
            TextView networkLabel = new TextView(this);
            headerNetworkLabel = networkLabel;
            networkLabel.setText(online ? "Network" : "Offline");
            networkLabel.setTextSize(11);
            networkLabel.setTypeface(PortalUi.sans(this, 600));
            networkLabel.setTextColor(online ? BrandTokens.GOOD
                    : BrandTokens.WARN);
            networkLabel.setSingleLine(true);
            LinearLayout.LayoutParams networkLabelParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            networkLabelParams.leftMargin = dp(6);
            network.addView(networkLabel, networkLabelParams);
        }
        LinearLayout.LayoutParams networkParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        networkParams.leftMargin = dp(8);
        header.addView(network, networkParams);
        if (wide) {
            // Portal centre cluster: TERM, Network, "Offline copy",
            // Notifications, Newsletters. The offline copy is this
            // device's replica; tapping it opens the Sync centre.
            headerPill(header, "hard-drive", "Offline copy",
                    "Offline copy on this device", false,
                    () -> selectRoute(ShellRoutes.SYNC_CENTRE, true));
        }
        headerNotifBadge = headerPill(header, "bell",
                wide ? "Notifications" : null, "Notifications", true,
                () -> selectRoute("notifications", true));
        headerNewsBadge = headerPill(header, "newspaper",
                wide ? "Newsletters" : null, "Newsletters", true,
                () -> selectRoute("newsletters", true));
        // Current module label (text-sm font-medium, pr-1): shown
        // at every width. Wide it sits in the right cluster before
        // Colour/Display; on phone it moves to the second header
        // row below instead of disappearing.
        headerModule = new TextView(this);
        ShellTabs.Tab current = ShellTabs.byRouteKey(selectedRouteKey);
        headerModule.setText(current == null ? "" : current.title);
        headerModule.setTextSize(14);
        headerModule.setTypeface(PortalUi.sans(this, 500));
        headerModule.setTextColor(BrandTokens.INK);
        headerModule.setSingleLine(true);
        headerModule.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout moduleRow = null;
        if (wide) {
            LinearLayout.LayoutParams moduleParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            moduleParams.leftMargin = dp(8);
            moduleParams.rightMargin = dp(4);
            header.addView(headerModule, moduleParams);
        } else {
            // Phone: second header row, as promised above, instead
            // of crowding menu/term/network/pills into one row.
            moduleRow = new LinearLayout(this);
            moduleRow.setOrientation(LinearLayout.HORIZONTAL);
            moduleRow.setGravity(Gravity.CENTER_VERTICAL);
            moduleRow.setBackgroundColor(BrandTokens.CARD);
            moduleRow.setPadding(dp(padX), 0, dp(padX), dp(8));
            // Weighted (0dp + weight) so the single-line module
            // label is bounded by the row and ellipsizes instead
            // of measuring wrap-content past the phone width and
            // clipping at the screen edge.
            moduleRow.addView(headerModule, PortalUi.weighted());
        }
        headerPill(header, "palette", wide ? "Colour" : null,
                "Colour settings", false, () -> showQuickDisplay());
        headerPill(header, "sliders", wide ? "Display" : null,
                "Display settings", false, () -> showQuickDisplay());
        wrap.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        if (moduleRow != null) {
            wrap.addView(moduleRow, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        wrap.addView(PortalUi.divider(this, BrandTokens.LINE));
        return wrap;
    }

    /**
     * Portal Colour / Display popover (rounded-2xl, p-16): the
     * Colour palette choices (Original / Forest / Royal /
     * Burgundy, each with primary/accent/paper swatches and a
     * check on the live one), animated/original background
     * colours, table density and reset. Palette taps retheme
     * the shell behind the dialog immediately and persist on
     * this device; the dialog itself is rebuilt in the new
     * palette so its chrome matches too.
     */
    private void showQuickDisplay() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView sub = PortalUi.muted(this,
                "Changes apply immediately and are saved on this device.");
        sub.setTextSize(12);
        column.addView(sub);
        TextView paletteLabel = PortalUi.filterLabel(this,
                "Colour palette");
        PortalUi.topMargin(paletteLabel, 12);
        column.addView(paletteLabel);
        final AlertDialog[] holder = new AlertDialog[1];
        for (final PortalPalette palette : PortalPalette.ALL) {
            column.addView(paletteRow(palette, () -> {
                if (holder[0] != null) holder[0].dismiss();
                applyPalette(palette);
                showQuickDisplay();
            }));
        }
        TextView coloursLabel = PortalUi.filterLabel(this,
                "Large background colours");
        PortalUi.topMargin(coloursLabel, 12);
        column.addView(coloursLabel);
        final Button animated = PortalUi.smallGhostButton(this,
                "Animated Colours");
        final Button original = PortalUi.smallGhostButton(this,
                "Original Colours");
        Runnable refresh = () -> {
            boolean on = ShellFlags.fromContext(this).animatedBackground();
            animated.setText(on ? "Animated Colours \u2713" : "Animated Colours");
            original.setText(on ? "Original Colours"
                    : "Original Colours \u2713");
            if (backdrop != null) {
                backdrop.setMotionEnabled(PortalUi.motionEnabled(this));
            }
        };
        animated.setOnClickListener(view -> {
            ShellFlags.saveAnimatedBackground(this, true);
            refresh.run();
        });
        original.setOnClickListener(view -> {
            ShellFlags.saveAnimatedBackground(this, false);
            refresh.run();
        });
        column.addView(animated);
        column.addView(original);
        Button density = PortalUi.smallGhostButton(this, densityLabel());
        density.setOnClickListener(view -> {
            ShellFlags.saveCompactDensity(this,
                    !ShellFlags.fromContext(this).compactDensity());
            flags = ShellFlags.fromContext(this);
            density.setText(densityLabel());
            selectRoute(selectedRouteKey, false);
        });
        column.addView(density);
        Button reset = PortalUi.smallGhostButton(this,
                "Reset display and follow school defaults");
        reset.setOnClickListener(view -> {
            ShellFlags.saveAnimatedBackground(this, true);
            ShellFlags.saveCompactDensity(this, false);
            flags = ShellFlags.fromContext(this);
            if (holder[0] != null) holder[0].dismiss();
            applyPalette(PortalPalette.DEFAULT);
            showQuickDisplay();
        });
        column.addView(reset);
        refresh.run();
        // Long content (4 palettes + display controls) scrolls
        // inside the dialog instead of overflowing small screens
        // or pushing the Close button off-screen: cap the scroll
        // area at 55% of the screen height (max 520dp).
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        int screenHeightPx = getResources().getDisplayMetrics()
                .heightPixels;
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Math.min(dp(520), screenHeightPx * 55 / 100)));
        holder[0] = PortalUi.showPortalDialog(PortalUi.portalDialog(
                this, "Quick display", null, scroll)
                .setNegativeButton("Close", null));
    }

    /**
     * One Colour palette choice: primary/accent/paper swatch
     * dots, name, and a check when live. 48dp touch row, whole
     * row tappable; selected row gets the accent-soft fill and
     * accent border, unselected the card/line treatment.
     */
    private View paletteRow(final PortalPalette palette,
            final Runnable action) {
        boolean selected = PortalPalette.current() == palette;
        LinearLayout row = PortalUi.row(this);
        row.setBackground(PortalUi.rounded(
                selected ? BrandTokens.BRASS_SOFT : BrandTokens.CARD,
                selected ? BrandTokens.BRASS : BrandTokens.LINE,
                PortalUi.RADIUS_MD, this));
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setMinimumHeight(dp(48));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(palette.label + " colour palette"
                + (selected ? ", selected" : ""));
        int[] swatches = {palette.primary, palette.accent,
                palette.paper};
        for (int swatch : swatches) {
            View dot = new View(this);
            dot.setBackground(PortalUi.rounded(swatch,
                    BrandTokens.LINE, 999, this));
            LinearLayout.LayoutParams dotParams =
                    new LinearLayout.LayoutParams(dp(20), dp(20));
            dotParams.rightMargin = dp(6);
            row.addView(dot, dotParams);
        }
        TextView name = PortalUi.bodySemibold(this, palette.label);
        name.setTextColor(BrandTokens.NAVY);
        row.addView(name, PortalUi.weighted());
        if (selected) {
            TextView check = PortalUi.bodySemibold(this, "\u2713");
            check.setTextColor(BrandTokens.BRASS);
            check.setTextSize(18);
            row.addView(check);
        }
        row.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        row.setLayoutParams(params);
        return row;
    }

    /** Portal-coloured AlertDialog buttons (info, semibold). */
    public static void styleDialogButtons(AlertDialog dialog) {
        PortalUi.stylePortalDialogButtons(dialog);
    }

    /**
     * Portal h-10 rounded-full header pill (px-3, text-xs
     * semibold, shadow-sm, 16dp Lucide icon). Label null =
     * icon-only below sm, exactly like the portal. Count badge
     * (brass-soft, px-2 py-0.5, 11px bold) always shown when
     * {@code withBadge}, including 0, as online. Returns badge.
     */
    private TextView headerPill(LinearLayout header, String icon,
            String label, String description, boolean withBadge,
            final Runnable action) {
        LinearLayout pill = PortalUi.row(this);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, 999, this));
        pill.setPadding(dp(label == null ? 8 : 12), 0,
                dp(label == null ? 8 : 12), 0);
        pill.setElevation(dp(1));
        pill.setClickable(true);
        pill.setFocusable(true);
        pill.setContentDescription(description);
        pill.addView(PortalUi.icon(this, icon, BrandTokens.NAVY, 16));
        if (label != null) {
            TextView text = new TextView(this);
            text.setText(label);
            text.setTextSize(12);
            text.setTypeface(PortalUi.sans(this, 600));
            text.setTextColor(BrandTokens.NAVY);
            text.setSingleLine(true);
            LinearLayout.LayoutParams textParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            textParams.leftMargin = dp(6);
            pill.addView(text, textParams);
        }
        TextView badge = null;
        if (withBadge) {
            badge = new TextView(this);
            badge.setText("0");
            badge.setTextSize(11);
            badge.setTypeface(PortalUi.sans(this, 700));
            badge.setTextColor(BrandTokens.NAVY);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(PortalUi.rounded(
                    BrandTokens.BRASS_SOFT, 0, 999, this));
            badge.setPadding(dp(8), dp(2), dp(8), dp(2));
            LinearLayout.LayoutParams badgeParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            badgeParams.leftMargin = dp(6);
            pill.addView(badge, badgeParams);
        }
        pill.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        params.leftMargin = dp(label == null ? 6 : 8);
        header.addView(pill, params);
        return badge;
    }

    void updateHeaderBadges(int notifications, int newsletters) {
        unreadNotifications = notifications;
        unreadNewsletters = newsletters;
        if (headerNotifBadge != null) {
            headerNotifBadge.setText(notifications > 99 ? "99+"
                    : Integer.toString(notifications));
        }
        if (headerNewsBadge != null) {
            headerNewsBadge.setText(newsletters > 99 ? "99+"
                    : Integer.toString(newsletters));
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
        // Validated internet only: a captive portal / dead Wi-Fi must
        // read as offline, not "Network" (shared check with
        // MainActivity via ConnectivityWatcher).
        return com.mukuyujuniorschool.portal.sync.ConnectivityWatcher
                .hasValidatedInternet(this);
    }

    private void buildBottomBar() {
        // New offline system: no bottom bar (website has none).
        if (bottomBar != null) {
            bottomBar.removeAllViews();
            bottomBar.setVisibility(View.GONE);
        }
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
        // maxLines, not setSingleLine (hid labels in renders).
        button.setMaxLines(1);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setTypeface(PortalUi.sans(this, 600));
        button.setMinHeight(dp(44));
        button.setIncludeFontPadding(false);
        button.setTextColor(BrandTokens.ON_NAVY);
        button.setBackground(PortalUi.rounded(
                BrandTokens.NAVY_LIGHT, 0, PortalUi.RADIUS_LG, this));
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
     * Portal drawer: 320dp navy panel over a black/50 scrim.
     * Phone width uses the portal's mobile-drawer measurements
     * (styles.css @media max-width:1023px): head py-13, nav py-6,
     * rows h-46 text-16, footer mt-20 pt-16 pb-20. Wider screens
     * keep the desktop rows (h-56 text-20, head/nav/footer p-20/16).
     * Active row: teal-to-amber gradient, brass border, 3dp bar.
     */
    private boolean drawerMobile() {
        // The native drawer mirrors the desktop portal even on a phone. Its
        // fixed 320dp panel is still usable on every supported device.
        return false;
    }

    private View moreContent() {
        boolean mobile = drawerMobile();
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x80000000);
        scrim.setOnClickListener(view -> onBackPressed());
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(BrandTokens.NAVY);
        column.setElevation(dp(16));
        column.setClickable(true);
        LinearLayout head = PortalUi.row(this);
        head.setPadding(dp(20), dp(mobile ? 13 : 20), dp(20),
                dp(mobile ? 13 : 20));
        ImageView logo = new ImageView(this);
        logo.setImageResource(
                com.mukuyujuniorschool.portal.R.drawable.mukuyu_school_brand);
        logo.setContentDescription("Mukuyu Junior School");
        logo.setBackground(PortalUi.rounded(BrandTokens.WHITE, 0, 999, this));
        logo.setPadding(dp(2), dp(2), dp(2), dp(2));
        head.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titlesParams = PortalUi.weighted();
        titlesParams.leftMargin = dp(8);
        titles.setLayoutParams(titlesParams);
        // Portal order: MKJ chip above the serif title.
        TextView mkj = new TextView(this);
        mkj.setText("MKJ");
        boolean originalPalette = PortalPalette.current().isDefault();
        mkj.setTextColor(originalPalette ? 0xFFFFF4C4
                : BrandTokens.BRASS_SOFT);
        mkj.setTextSize(11);
        mkj.setTypeface(PortalUi.serif(this, 700));
        mkj.setLetterSpacing(0.18f);
        mkj.setBackground(PortalUi.rounded(0x33FFFFFF,
                originalPalette ? 0x6B8FEAFF
                        : BrandTokens.withAlpha(BrandTokens.BRASS_SOFT,
                                107),
                6, this));
        mkj.setPadding(dp(5), dp(1), dp(5), dp(1));
        LinearLayout.LayoutParams mkjParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        mkjParams.bottomMargin = dp(2);
        titles.addView(mkj, mkjParams);
        TextView title = PortalUi.serifHeading(this, "Mukuyu JSS", 20);
        title.setTextColor(BrandTokens.PAPER);
        title.setLineSpacing(0, 1.25f);
        titles.addView(title);
        TextView sub = new TextView(this);
        sub.setText("Exam portal");
        sub.setTextColor(BrandTokens.BRASS_SOFT);
        sub.setTextSize(16);
        sub.setTypeface(PortalUi.sans(this, 400));
        titles.addView(sub);
        head.addView(titles);
        LinearLayout close = PortalUi.row(this);
        close.setGravity(Gravity.CENTER);
        close.setBackground(PortalUi.rounded(0, 0, PortalUi.RADIUS_LG, this));
        close.setClickable(true);
        close.setFocusable(true);
        close.setContentDescription("Close main navigation");
        close.addView(PortalUi.icon(this, "x", BrandTokens.PAPER, 22));
        close.setOnClickListener(view -> onBackPressed());
        head.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));
        column.addView(head);
        column.addView(PortalUi.divider(this,
                BrandTokens.withAlpha(0xFFFFFFFF, 26)));
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(16), dp(mobile ? 6 : 16), dp(16),
                dp(mobile ? 6 : 16));
        boolean firstRow = true;
        for (ShellTabs.Tab tab : ShellTabs.visibleFor(role)) {
            int badge = "notifications".equals(tab.routeKey)
                    ? unreadNotifications
                    : "newsletters".equals(tab.routeKey)
                            ? unreadNewsletters : -1;
            nav.addView(menuRow(tab.title,
                    tab.routeKey.equals(drawerReturnRouteKey), badge, firstRow,
                    () -> selectRoute(tab.routeKey, true)));
            firstRow = false;
        }
        nav.addView(menuRow("Sync and conflicts",
                isSyncRoute(selectedRouteKey), -1, false,
                () -> selectRoute(ShellRoutes.SYNC_CENTRE, true)));
        nav.addView(menuRow("Downloads", false, -1, false,
                () -> startActivity(new Intent(this,
                        com.mukuyujuniorschool.portal.DownloadsActivity.class))));
        // Fullscreen toggle lives in the drawer now that the
        // bottom bar is gone (website arrangement); Back exits.
        nav.addView(menuRow(fullscreen
                        ? "Exit full screen" : "Full screen",
                false, -1, false,
                () -> {
                    setFullscreen(!fullscreen);
                    selectRoute(drawerReturnRouteKey, false);
                }));
        if (online) {
            nav.addView(menuRow("Open school portal", false, -1, false,
                    () -> openPortal(selectedRouteKey)));
        }
        column.addView(nav);
        if (mobile) {
            View spacer = new View(this);
            column.addView(spacer, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(20)));
        }
        column.addView(PortalUi.divider(this,
                BrandTokens.withAlpha(0xFFFFFFFF, 38)));
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(dp(20), dp(mobile ? 16 : 20), dp(20), dp(20));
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
        signOut.setMinHeight(dp(44));
        signOut.setPadding(0, 0, 0, 0);
        signOut.setElevation(0);
        signOut.setStateListAnimator(null);
        signOut.setBackground(PortalUi.rounded(0, 0, PortalUi.RADIUS_LG, this));
        signOut.setContentDescription("Sign out");
        signOut.setOnClickListener(view -> signOutOffline());
        LinearLayout.LayoutParams signOutParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        signOutParams.topMargin = dp(12);
        footer.addView(signOut, signOutParams);
        column.addView(footer);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BrandTokens.NAVY);
        scroll.addView(column);
        int screenDp = (int) (getResources().getDisplayMetrics()
                .widthPixels
                / getResources().getDisplayMetrics().density);
        int drawerWidth = dp(com.mukuyujuniorschool.portal
                .PortalDesktopPolicy.offlineDrawerWidthDp(screenDp));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                drawerWidth, FrameLayout.LayoutParams.MATCH_PARENT);
        params.gravity = Gravity.START;
        scrim.addView(scroll, params);
        return scrim;
    }

    private View menuRow(String label, boolean selected, int badgeCount,
            boolean firstRow, final Runnable action) {
        boolean mobile = drawerMobile();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (selected) {
            // Teal-to-amber under Original; palette info-to-accent
            // under Forest/Royal/Burgundy so the active row
            // rethemes with the drawer.
            int[] activeStops = PortalPalette.current().isDefault()
                    ? new int[]{0x402DD4BF, 0x33FBBF24}
                    : new int[]{BrandTokens.withAlpha(BrandTokens.INFO, 64),
                            BrandTokens.withAlpha(BrandTokens.BRASS, 51)};
            android.graphics.drawable.GradientDrawable gradient =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable
                                    .Orientation.LEFT_RIGHT,
                            activeStops);
            gradient.setCornerRadius(
                    PortalUi.dpFloat(this, PortalUi.RADIUS_XL));
            gradient.setStroke(dp(1), BrandTokens.DRAWER_ACTIVE_BORDER);
            row.setBackground(gradient);
            row.setElevation(dp(2));
        }
        // Inset 3dp bar (portal box-shadow inset), slot always
        // present so labels do not shift between rows.
        View bar = new View(this);
        bar.setBackgroundColor(selected
                ? BrandTokens.DRAWER_ACTIVE_BAR : 0x00000000);
        row.addView(bar, new LinearLayout.LayoutParams(dp(3),
                LinearLayout.LayoutParams.MATCH_PARENT));
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setTextSize(mobile ? 16 : 20);
        button.setTypeface(PortalUi.sans(this, 700));
        button.setTextColor(selected ? BrandTokens.PAPER
                : BrandTokens.withAlpha(BrandTokens.PAPER, 230));
        button.setMinHeight(dp(mobile ? 46 : 56));
        // px-16 total: 3dp bar slot + 13dp label padding.
        button.setPadding(dp(13), 0, dp(16), 0);
        button.setElevation(0);
        button.setStateListAnimator(null);
        button.setBackground(PortalUi.rounded(0, 0, PortalUi.RADIUS_XL, this));
        button.setContentDescription(label + (selected ? ", selected" : ""));
        button.setOnClickListener(view -> action.run());
        row.addView(button, PortalUi.weighted());
        if (badgeCount > 0) {
            TextView badge = new TextView(this);
            badge.setText(badgeCount > 99 ? "99+"
                    : Integer.toString(badgeCount));
            badge.setTextSize(12);
            badge.setTypeface(PortalUi.sans(this, 700));
            badge.setTextColor(BrandTokens.NAVY);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(PortalUi.rounded(
                    BrandTokens.BRASS_SOFT, 0, 999, this));
            badge.setPadding(dp(10), dp(4), dp(10), dp(4));
            LinearLayout.LayoutParams badgeParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            badgeParams.rightMargin = dp(16);
            row.addView(badge, badgeParams);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(mobile ? 46 : 56));
        // Portal space-y-2: gap between rows only, not above first.
        params.topMargin = firstRow ? 0 : dp(8);
        row.setLayoutParams(params);
        return row;
    }

    /** Portal footer sign-out: clears the offline session only;
     *  enrolment, records and pending work are preserved. */
    private void signOutOffline() {
        // Generated report PDFs hold learner data: purge working
        // cache on sign-out (records/pending work preserved).
        final android.content.Context appContext =
                getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                com.mukuyujuniorschool.portal.reports
                        .ReportFileActions.purgeReportCache(appContext);
            }
        }, "report-cache-purge").start();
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
        startActivity(offlineSetupIntent());
        finish();
    }

    /**
     * Portal main column cap: the online page column is centred
     * (mx-auto) at the 1280 desktop canvas width instead of
     * stretching edge to edge, so on tablets/landscape the
     * content keeps the portal measure and the animated backdrop
     * shows in the margins. Phones are unaffected (below cap).
     */
    static final int PAGE_MAX_WIDTH_DP = 1280;

    /** Page column width at a screen width. Pure for width tests. */
    static int pageColumnWidthDp(int screenWidthDp) {
        return Math.min(PAGE_MAX_WIDTH_DP, Math.max(0, screenWidthDp));
    }

    LinearLayout pageColumn() {
        // Portal main: px-16 py-24 over the animated backdrop
        // (transparent here so the beams show through the paper),
        // centred at PAGE_MAX_WIDTH_DP. The cap is enforced in
        // onMeasure (not just LayoutParams) so it holds whatever
        // parent the column lands in; scroll() centres it.
        LinearLayout column = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec,
                    int heightSpec) {
                int capPx = dp(PAGE_MAX_WIDTH_DP);
                if (View.MeasureSpec.getMode(widthSpec)
                        != View.MeasureSpec.UNSPECIFIED) {
                    capPx = Math.min(capPx,
                            View.MeasureSpec.getSize(widthSpec));
                }
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(
                        capPx, View.MeasureSpec.AT_MOST), heightSpec);
            }
        };
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(24), dp(16), dp(24));
        column.setTag(PAGE_COLUMN_TAG);
        return column;
    }

    private static final String PAGE_COLUMN_TAG = "portal-page-column";

    ScrollView scroll(View child) {
        ScrollView scroll = new ScrollView(this);
        if (PAGE_COLUMN_TAG.equals(child.getTag())) {
            // Centre the capped page column in the viewport
            // (portal mx-auto); other scroll children keep the
            // default full-width placement.
            ScrollView.LayoutParams params = new ScrollView.LayoutParams(
                    ScrollView.LayoutParams.MATCH_PARENT,
                    ScrollView.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_HORIZONTAL);
            scroll.addView(child, params);
        } else {
            scroll.addView(child);
        }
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

    /** Selection prefs are per-account: another account on this
     *  device must not inherit grade/stream/learner labels. Legacy
     *  unscoped keys are ignored once (selection re-heals). */
    private String selectionPrefix() {
        String scope = accountId == null || accountId.isEmpty()
                ? "none"
                : Integer.toHexString(accountId.hashCode());
        return ShellFlags.KEY_SELECTION_PREFIX + scope + ".";
    }

    private ShellSelection loadSelection(SharedPreferences prefs) {
        ShellSelection out = new ShellSelection();
        String prefix = selectionPrefix();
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
        // Legacy single "periodExplicit" is deliberately ignored
        // (it cannot say which field was picked): both fields heal
        // to the active period once, then persist split below.
        out.yearExplicit = prefs.getBoolean(prefix + "yearExplicit", false);
        out.termExplicit = prefs.getBoolean(prefix + "termExplicit", false);
        return out;
    }

    void persistSelection() {
        String prefix = selectionPrefix();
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
                .putBoolean(prefix + "yearExplicit", selection.yearExplicit)
                .putBoolean(prefix + "termExplicit", selection.termExplicit)
                .remove(prefix + "periodExplicit")
                .apply();
    }

    int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
