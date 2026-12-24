package com.mukuyujuniorschool.portal.provisioning;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.BuildConfig;
import com.mukuyujuniorschool.portal.offlineauth.AndroidAuthClock;
import com.mukuyujuniorschool.portal.offlineauth.DeviceTokenWrap;
import com.mukuyujuniorschool.portal.offlineauth.KeystoreOuterWrap;
import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager;
import com.mukuyujuniorschool.portal.offlineauth.RoleCategory;
import com.mukuyujuniorschool.portal.offlineauth.SharedPreferencesOfflineAuthStorage;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import com.mukuyujuniorschool.portal.shell.NativeShellActivity;
import com.mukuyujuniorschool.portal.shell.ShellFlags;
import com.mukuyujuniorschool.portal.shell.ShellLoginView;
import com.mukuyujuniorschool.portal.structured.DatabaseKeyManager;
import com.mukuyujuniorschool.portal.structured.DeviceEnrolmentEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.StructuredDbEncryptionGate;
import com.mukuyujuniorschool.portal.sync.HttpSyncTransport;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.NativeSyncFlags;
import com.mukuyujuniorschool.portal.sync.SyncManifestStore;
import com.mukuyujuniorschool.portal.sync.SyncScheduler;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Visible offline-setup entry point, launched from MainActivity's
 * "Offline" button and from the native shell's first-sync surface.
 *
 * <p>Flow: on open it automatically checks the server capabilities
 * handshake. If the server gate is closed it shows the plain status
 * ("Offline sync not enabled by school admin yet" + what is needed)
 * and collects no credential. If the server is open but the
 * structured-database encryption gate still blocks real-account
 * enrolment, that is surfaced honestly and nothing is downloaded.
 * Only when both gates allow does it collect sign-in + offline PIN
 * and run {@link FirstSyncCoordinator}; the engine/push/shell/
 * provisioning flags are persisted as enabled and the sync scheduler
 * is started only after first sync verifies READY. Legacy WebView
 * behaviour is untouched while not enrolled.
 *
 * <p>Secrets: the password is passed to the login call only, never
 * stored or logged; the PIN char array is wiped after the attempt;
 * the device token is Keystore-wrapped by {@link DeviceTokenWrap}.
 */
public final class OfflineSetupActivity extends Activity {
    /**
     * Launched automatically after an online login was detected
     * (MainActivity.maybeAutoInitOffline): no manual Offline tap.
     * Interrupted downloads resume immediately; a first enrolment
     * goes straight to capabilities → sign-in + PIN.
     */
    public static final String EXTRA_AUTO_INIT = "auto_init";
    public static final String EXTRA_DETECTED_ACCOUNT_ID = "detected_account_id";
    /**
     * Shell route the user was heading to when the session gate
     * sent them here (e.g. "reports" from a results deep link, or
     * the route on screen when the session lapsed). After PIN
     * unlock the shell reopens there instead of always landing on
     * Overview and losing the requested results screen.
     */
    public static final String EXTRA_RETURN_ROUTE = "return_route";

    /**
     * Only a plain shell route key may round-trip through setup;
     * anything else falls back to Overview. NativeShellActivity
     * still checks the route is visible for the role.
     */
    static String sanitizedReturnRoute(String route) {
        if (route == null) return "home";
        String trimmed = route.trim();
        return trimmed.matches("[a-z][a-z0-9_]*") ? trimmed : "home";
    }

    private String returnRoute() {
        Intent intent = getIntent();
        return sanitizedReturnRoute(intent == null ? null
                : intent.getStringExtra(EXTRA_RETURN_ROUTE));
    }

    private static final String INSTALLATION_PREFS = "mukuyu_android_installation";
    private static final String INSTALLATION_ID_KEY = "installation_id";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView titleView;
    private TextView statusView;
    private ProgressBar progressView;
    private Button primaryButton;
    private Button secondaryButton;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showStatusScreen();
        ProvisioningState state = new ProvisioningState(this);
        if (state.stage == ProvisioningState.Stage.READY && state.accountId != null) {
            // Enrolment already verified on this device: make sure the
            // post-enrolment flags/scheduler are in place and offer the
            // native shell. This never runs before a READY first sync.
            enableFlagsAndSchedule(state.accountId);
            // Already authenticated (live cached session from online
            // sign-in or a recent PIN unlock): open the shell directly.
            // No repeated offline PIN/password just because connectivity
            // dropped or the user re-entered the app. The PIN is asked
            // again only when the session has lapsed or after sign-out.
            if (authManager().validateSession(state.accountId, null,
                    state.role) == OfflineAuthManager.SessionStatus.VALID) {
                openShellHome(state.accountId, state.role);
                finish();
                return;
            }
            showPinUnlock(state);
            return;
        }
        if (state.stage != ProvisioningState.Stage.READY
                && state.canOpenDownloadedRecordsOffline(
                        ShellFlags.fromContext(this).shellEnabled(),
                        authManager().enrolledAccountIdOrNull())
                && !com.mukuyujuniorschool.portal.sync.ConnectivityWatcher
                        .hasValidatedInternet(this)) {
            // Downloaded records + PIN survive a failed refresh that
            // knocked the stage to FAILED/BOOTSTRAP: offline, open
            // them (live session or PIN) instead of a resume screen
            // that can only demand the internet the user has not got.
            // Online, the resumable branch below repairs first.
            // canOpenDownloadedRecordsOffline already proved this
            // account earned READY earlier (shell enabled + PIN
            // account match), so migrate its account-scoped report
            // flag too; the session/PIN gate below still decides
            // who may actually open the records.
            com.mukuyujuniorschool.portal.reports.ReportFlags
                    .enableAfterSuccessfulEnrolment(this, state.accountId);
            if (authManager().validateSession(state.accountId, null,
                    state.role) == OfflineAuthManager.SessionStatus.VALID) {
                openShellHome(state.accountId, state.role);
                finish();
                return;
            }
            showPinUnlock(state);
            return;
        }
        if (state.accountId != null && state.isResumable()) {
            // A previous attempt enrolled this device but did not
            // finish downloading. Resume with the stored device token
            // instead of sending the user back through sign-in; the
            // download continues from its saved position. When
            // auto-init launched us (online login just detected) the
            // resume starts immediately — no Resume tap.
            if (getIntent() != null && getIntent()
                    .getBooleanExtra(EXTRA_AUTO_INIT, false)) {
                resumeEnrolled();
            } else {
                showResumeScreen(state);
            }
            return;
        }
        checkCapabilities();
    }

    /**
     * READY device: offline records open only after the offline PIN
     * verifies (OfflineAuthManager.unlock, with lockout/expiry).
     * No network is needed. Forgotten PIN: sign in again online,
     * which re-enrols a new PIN and keeps downloaded records.
     */
    private void showPinUnlock(final ProvisioningState state) {
        showStatusScreen();
        setStatus("Offline mode ready",
                "Enter your offline PIN to open the records already "
                        + "downloaded on this device. No internet is "
                        + "needed.", false);
        // Cancelling the PIN dialog must not dead-end here (Main
        // already finished; Back exits): the primary button always
        // re-opens PIN entry.
        primaryButton.setText("Enter offline PIN");
        primaryButton.setContentDescription(
                "Enter your offline PIN to open downloaded records");
        primaryButton.setVisibility(View.VISIBLE);
        primaryButton.setOnClickListener(view -> showPinUnlock(state));
        secondaryButton.setText("Sign in again online");
        secondaryButton.setOnClickListener(view -> checkCapabilities());
        final EditText pinField = pinEditText("Offline PIN");
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        column.setPadding(pad, pad, pad, pad);
        column.addView(pinField);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Offline PIN")
                .setMessage("Enter the " + OfflineAuthManager.PIN_LENGTH
                        + "-digit PIN you chose during offline setup.")
                .setView(column)
                .setPositiveButton("Unlock", null)
                .setNegativeButton("Cancel", null)
                .setCancelable(false)
                .create();
        dialog.setOnShowListener(shown -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(view -> {
                        char[] pin = pinField.getText().toString()
                                .toCharArray();
                        pinField.setText("");
                        OfflineAuthManager authManager = authManager();
                        OfflineAuthManager.UnlockResult result;
                        try {
                            result = authManager.unlock(pin);
                        } finally {
                            Arrays.fill(pin, '\0');
                        }
                        byte[] dek = result.dek();
                        if (dek != null) Arrays.fill(dek, (byte) 0);
                        switch (result.status) {
                            case SUCCESS:
                                dialog.dismiss();
                                // Cold start goes straight into the
                                // portal-identical shell (Overview),
                                // exactly like opening the portal —
                                // no intermediate "Open offline app"
                                // tap. READY data/PIN/outbox untouched.
                                openShellHome(state.accountId, state.role);
                                finish();
                                break;
                            case LOCKED_OUT:
                                dialog.setMessage("Too many wrong PINs. "
                                        + "Try again in about "
                                        + Math.max(1L, (result
                                                .lockoutRemainingMillis
                                                + 59999L) / 60000L)
                                        + " minute(s).");
                                break;
                            case EXPIRED_REQUIRES_ONLINE:
                                dialog.dismiss();
                                setStatus("Offline access expired",
                                        "Connect to the internet and sign "
                                                + "in again to renew offline "
                                                + "access. Downloaded records "
                                                + "are kept.", false);
                                break;
                            case NOT_ENROLLED:
                            case CORRUPT_RECORD:
                                dialog.dismiss();
                                setStatus("Offline PIN not set up",
                                        "Connect to the internet and sign "
                                                + "in again to set an offline "
                                                + "PIN. Downloaded records are "
                                                + "kept.", false);
                                break;
                            default:
                                dialog.setMessage("That PIN was not "
                                        + "accepted. Try again.");
                                break;
                        }
                    });
        });
        dialog.show();
        NativeShellActivity.styleDialogButtons(dialog);
    }

    private void showResumeScreen(ProvisioningState state) {
        showStatusScreen();
        String detail = state.failureMessage == null
                ? "Offline setup started on this device but the download"
                        + " did not finish. Resume it while online; it"
                        + " continues where it stopped and nothing is"
                        + " downloaded twice."
                : state.failureMessage;
        setStatus("Offline setup is not complete yet", detail, false);
        primaryButton.setText("Resume download");
        primaryButton.setContentDescription(
                "Resume the offline download with the stored enrolment");
        primaryButton.setVisibility(View.VISIBLE);
        primaryButton.setOnClickListener(view -> resumeEnrolled());
        secondaryButton.setText("Sign in again");
        secondaryButton.setOnClickListener(view -> checkCapabilities());
    }

    /**
     * Check again: when this device is already enrolled, unwrap the
     * stored device token and resume first sync (the download
     * continues from its persisted cursor). Only a device with no
     * enrolment goes through the capabilities/sign-in flow. The old
     * behaviour re-ran capabilities and re-login forever without ever
     * resuming, so a partial download could never complete.
     */
    private void checkAgain() {
        ProvisioningState state = new ProvisioningState(this);
        if (state.accountId != null && state.stage != ProvisioningState.Stage.READY) {
            resumeEnrolled();
        } else {
            checkCapabilities();
        }
    }

    private void resumeEnrolled() {
        if (busy) return;
        busy = true;
        final FirstSyncView[] viewRef = new FirstSyncView[1];
        FirstSyncView firstSyncView = new FirstSyncView(this, new FirstSyncView.Listener() {
            @Override public void onRetryOrResume() {
                if (!busy) checkAgain();
            }
            @Override public void onTestReadiness() {
                if (!busy) testReadiness();
            }
        });
        viewRef[0] = firstSyncView;
        firstSyncView.showStage(ProvisioningState.Stage.BOOTSTRAP,
                "Resuming your offline download…");
        PortalUi.applySystemBarInsets(firstSyncView);
        setContentView(firstSyncView);
        final String baseUrl = NativeSyncFlags.fromContext(this).baseUrl();
        final Map<String, Integer> applied = new HashMap<String, Integer>();
        final Map<String, Integer> expected = new HashMap<String, Integer>();
        executor.execute(() -> {
            DatabaseKeyManager.OpenedDatabase opened = null;
            try {
                if (!DatabaseKeyManager.hasKeyRecord(this)) {
                    runOnUiThread(() -> {
                        busy = false;
                        if (!isFinishing() && !isDestroyed()) checkCapabilities();
                    });
                    return;
                }
                opened = DatabaseKeyManager.openEncryptedDatabase(this);
                MukuyuNativeDatabase db = opened.db;
                ProvisioningState state = new ProvisioningState(this);
                DeviceEnrolmentEntity enrolment = state.accountId == null ? null
                        : db.syncDao().deviceEnrolment(state.accountId);
                OfflineAuthManager authManager = new OfflineAuthManager(
                        new SharedPreferencesOfflineAuthStorage(this),
                        new KeystoreOuterWrap(), new AndroidAuthClock());
                boolean pinReady = enrolment != null
                        && enrolment.accountId.equals(
                                authManager.enrolledAccountIdOrNull());
                if (enrolment == null || enrolment.tokenCipher == null
                        || enrolment.revokedAt != null || !pinReady) {
                    // No usable stored enrolment/PIN: sign-in + PIN
                    // setup is the honest path (bootstrap still
                    // resumes from its saved cursor after login).
                    runOnUiThread(() -> {
                        busy = false;
                        if (!isFinishing() && !isDestroyed()) checkCapabilities();
                    });
                    return;
                }
                String deviceToken;
                try {
                    deviceToken = new DeviceTokenWrap()
                            .unwrapToken(enrolment.tokenCipher);
                } catch (Exception unwrapFailure) {
                    runOnUiThread(() -> {
                        busy = false;
                        if (!isFinishing() && !isDestroyed()) checkCapabilities();
                    });
                    return;
                }
                NativeSyncClient client = new NativeSyncClient(
                        new HttpSyncTransport(baseUrl, BuildConfig.VERSION_CODE));
                boolean featurePush = false;
                try {
                    featurePush = client.capabilities().featurePush;
                } catch (Exception ignored) {
                    // Resume still attempts the download; the engine
                    // surfaces the real connection error with retries.
                }
                final DeviceTokenWrap tokenWrap = new DeviceTokenWrap();
                FirstSyncCoordinator coordinator = new FirstSyncCoordinator(
                        this, db,
                        new NativeSyncFlags(true, featurePush, baseUrl),
                        new ProvisioningFlags(true),
                        client,
                        new FirstSyncCoordinator.TokenWrapper() {
                            @Override public String wrap(String token) throws Exception {
                                return tokenWrap.wrapToken(token);
                            }
                            @Override public String unwrap(String cipher) throws Exception {
                                return tokenWrap.unwrapToken(cipher);
                            }
                        },
                        new FirstSyncCoordinator.PinEnroller() {
                            @Override public boolean isEnrolled(String accountId) {
                                return accountId != null && accountId.equals(
                                        authManager.enrolledAccountIdOrNull());
                            }
                            @Override public void enrol(String accountId, String role,
                                                        String grantValidUntil) {
                                throw new IllegalStateException(
                                        "Offline PIN setup needs sign-in.");
                            }
                        });
                attachProgress(coordinator, viewRef, applied, expected);
                FirstSyncCoordinator.Result result = coordinator.resume(deviceToken);
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (result != null && ("DEVICE_TOKEN_INVALID".equals(result.failureCode)
                            || "NOT_ENROLLED".equals(result.failureCode))) {
                        // Stored token no longer accepted: re-login
                        // replaces it; downloaded records are kept.
                        checkCapabilities();
                        return;
                    }
                    onFirstSyncResult(result);
                });
            } catch (DatabaseKeyManager.KeyUnavailableException failure) {
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    showCheckAgain("Offline records could not be opened",
                            "The encrypted offline database on this phone could "
                                    + "not be opened. Nothing was erased. "
                                    + "Please contact the school admin before "
                                    + "trying again.");
                });
            } finally {
                if (opened != null) opened.close();
            }
        });
    }

    /** Offline readiness re-check; needs no connection. */
    private void testReadiness() {
        if (busy) return;
        busy = true;
        executor.execute(() -> {
            DatabaseKeyManager.OpenedDatabase opened = null;
            try {
                ProvisioningState state = new ProvisioningState(this);
                if (state.accountId == null
                        || !DatabaseKeyManager.hasKeyRecord(this)) {
                    runOnUiThread(() -> {
                        busy = false;
                        if (!isFinishing() && !isDestroyed()) {
                            showCheckAgain("Offline mode not ready",
                                    "Offline mode is not set up on this"
                                            + " device yet.");
                        }
                    });
                    return;
                }
                opened = DatabaseKeyManager.openEncryptedDatabase(this);
                ReadinessVerifier.ReadyReport report = new ReadinessVerifier(
                        opened.db, new SyncManifestStore(this), authManager())
                        .verify(state.accountId, -1, System.currentTimeMillis());
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (report.isReady()) {
                        // Persist READY: without it the next cold
                        // airplane start failed the routing gate even
                        // though readiness had just verified.
                        state.transition(ProvisioningState.Stage.READY,
                                state.accountId, state.role);
                        enableFlagsAndSchedule(state.accountId);
                        showReady(state.accountId, state.role,
                                "Offline mode is ready on this device.");
                    } else {
                        showCheckAgain("Offline mode not ready", report.detail());
                    }
                });
            } catch (DatabaseKeyManager.KeyUnavailableException failure) {
                runOnUiThread(() -> {
                    busy = false;
                    if (!isFinishing() && !isDestroyed()) {
                        showCheckAgain("Offline records could not be opened",
                                "The encrypted offline database on this phone"
                                        + " could not be opened. Nothing was erased.");
                    }
                });
            } finally {
                if (opened != null) opened.close();
            }
        });
    }

    private void attachProgress(FirstSyncCoordinator coordinator,
                                final FirstSyncView[] viewRef,
                                final Map<String, Integer> applied,
                                final Map<String, Integer> expected) {
        coordinator.setProgressListener(new FirstSyncCoordinator.ProgressListener() {
            @Override public void onStage(ProvisioningState.Stage stage,
                                          String detail) {
                runOnUiThread(() -> {
                    if (viewRef[0] != null && !isFinishing() && !isDestroyed()) {
                        viewRef[0].showStage(stage, detail);
                    }
                });
            }
            @Override public void onModuleProgress(String entity,
                                                   int appliedCount,
                                                   int expectedCount) {
                synchronized (applied) {
                    applied.put(entity, appliedCount);
                    expected.put(entity, expectedCount);
                }
                runOnUiThread(() -> {
                    if (viewRef[0] != null && !isFinishing() && !isDestroyed()) {
                        synchronized (applied) {
                            viewRef[0].showModuleProgress(
                                    new HashMap<String, Integer>(applied),
                                    new HashMap<String, Integer>(expected));
                        }
                    }
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // Capabilities check (automatic on open / Check again)
    // ------------------------------------------------------------------

    private void checkCapabilities() {
        if (busy) return;
        busy = true;
        showStatusScreen();
        setStatus("Offline setup",
                "Checking whether the school system has opened offline enrolment…",
                true);
        primaryButton.setVisibility(View.GONE);
        secondaryButton.setText("Back");
        secondaryButton.setOnClickListener(view -> finish());
        final String baseUrl = NativeSyncFlags.fromContext(this).baseUrl();
        executor.execute(() -> {
            NativeSyncClient client = new NativeSyncClient(
                    new HttpSyncTransport(baseUrl, BuildConfig.VERSION_CODE));
            try {
                NativeSyncClient.Capabilities capabilities = client.capabilities();
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    onCapabilities(capabilities);
                });
            } catch (IOException failure) {
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    showCheckAgain("No connection to the school system",
                            OfflineSetupPolicy.failureMessageForCode(
                                    "NETWORK", null, 0));
                });
            } catch (NativeSyncClient.ApiException failure) {
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    showCheckAgain("Offline setup could not be checked",
                            OfflineSetupPolicy.failureMessageFor(failure));
                });
            }
        });
    }

    private void onCapabilities(NativeSyncClient.Capabilities capabilities) {
        OfflineSetupPolicy.Decision decision = OfflineSetupPolicy.decide(
                capabilities, StructuredDbEncryptionGate.canEnrolRealAccountsNow());
        switch (decision) {
            case READY_TO_ENROL:
                // Already signed in online (WebView session cookie):
                // PIN-only setup, no second password. Without a
                // session cookie the sign-in form is the honest path.
                String cookie = sessionCookie();
                if (cookie != null) {
                    showPinOnlySetup(capabilities, cookie);
                } else {
                    showSignIn(capabilities);
                }
                break;
            case ENCRYPTION_GATE_BLOCKED:
            case SERVER_GATE_CLOSED:
            default:
                showCheckAgain(OfflineSetupPolicy.titleFor(decision),
                        OfflineSetupPolicy.messageFor(decision,
                                StructuredDbEncryptionGate.currentBlockingReason()));
                break;
        }
    }

    // ------------------------------------------------------------------
    // Sign-in + PIN + first sync (only when both gates allow)
    // ------------------------------------------------------------------

    private String sessionCookie() {
        try {
            String baseUrl = NativeSyncFlags.fromContext(this).baseUrl();
            String cookie = CookieManager.getInstance().getCookie(baseUrl);
            return cookie == null || cookie.trim().isEmpty() ? null : cookie;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** PIN-only first setup from the online session. */
    private void showPinOnlySetup(
            final NativeSyncClient.Capabilities capabilities,
            final String cookie) {
        showStatusScreen();
        setStatus("Set up offline mode",
                "You are signed in online, so offline mode sets up "
                        + "automatically — no password again and no "
                        + "pairing. Choose an offline PIN and your "
                        + "records download to this phone.", false);
        primaryButton.setText("Choose offline PIN");
        primaryButton.setContentDescription("Choose an offline PIN and start download");
        primaryButton.setVisibility(View.VISIBLE);
        primaryButton.setOnClickListener(view -> promptForPin(
                pin -> runFirstSync(capabilities, null, null, pin, cookie)));
        secondaryButton.setText("Back to portal");
        secondaryButton.setOnClickListener(view -> finish());
    }

    private void showSignIn(final NativeSyncClient.Capabilities capabilities) {
        showSignIn(capabilities, null);
    }

    private void showSignIn(final NativeSyncClient.Capabilities capabilities,
                            String noticeOverride) {
        final ShellLoginView[] loginRef = new ShellLoginView[1];
        ShellLoginView loginView = new ShellLoginView(this, (email, password) -> {
            if (email == null || email.isEmpty() || password == null || password.isEmpty()) {
                if (loginRef[0] != null) {
                    loginRef[0].showError("Enter your school email and password.");
                }
                return;
            }
            promptForPin(pin -> runFirstSync(capabilities, email, password, pin, null));
        });
        loginRef[0] = loginView;
        boolean autoInit = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_AUTO_INIT, false);
        loginView.showNotice(noticeOverride != null ? noticeOverride
                : autoInit
                ? "You are signed in online, so offline mode is being set "
                        + "up automatically — no pairing or extra setup. "
                        + "Confirm your password once and choose an offline "
                        + "PIN; your records then download to this phone and "
                        + "the app works exactly the same without internet. "
                        + "You will not be asked again on this phone."
                : OfflineSetupPolicy.signInBanner(capabilities));
        PortalUi.applySystemBarInsets(loginView);
        setContentView(loginView);
    }

    private void promptForPin(final PinCallback callback) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(BrandTokens.CARD);
        int pad = dp(20);
        column.setPadding(pad, pad, pad, pad);
        TextView label = new TextView(this);
        label.setText("Choose a " + OfflineAuthManager.PIN_LENGTH
                + "-digit offline PIN. You will use it to open offline records "
                + "on this phone.");
        label.setTextColor(BrandTokens.INK);
        label.setTextSize(14);
        label.setTypeface(PortalUi.sans(this, 400));
        column.addView(label);
        final EditText pinField = pinEditText("Offline PIN");
        final EditText confirmField = pinEditText("Repeat offline PIN");
        column.addView(pinField);
        column.addView(confirmField);
        new AlertDialog.Builder(this)
                .setTitle("Offline PIN")
                .setView(column)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Start download", (dialog, which) -> {
                    char[] pin = pinField.getText().toString().toCharArray();
                    char[] confirm = confirmField.getText().toString().toCharArray();
                    boolean valid = OfflineAuthManager.isValidPinFormat(pin)
                            && Arrays.equals(pin, confirm);
                    Arrays.fill(confirm, '\0');
                    pinField.setText("");
                    confirmField.setText("");
                    if (!valid) {
                        Arrays.fill(pin, '\0');
                        new AlertDialog.Builder(this)
                                .setTitle("PIN not accepted")
                                .setMessage("Enter the same "
                                        + OfflineAuthManager.PIN_LENGTH
                                        + "-digit PIN twice.")
                                .setPositiveButton("OK", null)
                                .show();
                        return;
                    }
                    callback.onPin(pin);
                })
                .show();
    }

    private interface PinCallback {
        void onPin(char[] pin);
    }

    private EditText pinEditText(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setContentDescription(hint);
        field.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        PortalUi.styleInput(field);
        return field;
    }

    private void runFirstSync(final NativeSyncClient.Capabilities capabilities,
                              final String email, final String password,
                              final char[] pin, final String sessionCookie) {
        if (busy) {
            Arrays.fill(pin, '\0');
            return;
        }
        busy = true;
        final FirstSyncView[] viewRef = new FirstSyncView[1];
        FirstSyncView firstSyncView = new FirstSyncView(this, new FirstSyncView.Listener() {
            @Override public void onRetryOrResume() {
                if (!busy) checkAgain();
            }
            @Override public void onTestReadiness() {
                if (!busy) testReadiness();
            }
        });
        viewRef[0] = firstSyncView;
        firstSyncView.showStage(ProvisioningState.Stage.CAPABILITIES,
                "Starting offline setup…");
        PortalUi.applySystemBarInsets(firstSyncView);
        setContentView(firstSyncView);

        final String baseUrl = NativeSyncFlags.fromContext(this).baseUrl();
        final Map<String, Integer> applied = new HashMap<String, Integer>();
        final Map<String, Integer> expected = new HashMap<String, Integer>();
        executor.execute(() -> {
            DatabaseKeyManager.OpenedDatabase opened = null;
            byte[] dek = null;
            try {
                // Encryption first, before the database is created or any
                // record is written: establish/load the database DEK
                // (converting any plaintext pilot database), open
                // encrypted, and only then log in and enrol the PIN
                // around that same DEK. Re-enrolment therefore reuses the
                // existing database key and can never orphan it.
                dek = DatabaseKeyManager.ensureKeyForEnrolment(this);
                opened = DatabaseKeyManager.openEncryptedDatabase(this, dek);
                MukuyuNativeDatabase db = opened.db;
                NativeSyncClient client = new NativeSyncClient(
                        new HttpSyncTransport(baseUrl, BuildConfig.VERSION_CODE));
                final DeviceTokenWrap tokenWrap = new DeviceTokenWrap();
                FirstSyncCoordinator.TokenWrapper wrapper =
                        new FirstSyncCoordinator.TokenWrapper() {
                            @Override public String wrap(String deviceToken) throws Exception {
                                return tokenWrap.wrapToken(deviceToken);
                            }
                            @Override public String unwrap(String tokenCipher) throws Exception {
                                return tokenWrap.unwrapToken(tokenCipher);
                            }
                        };
                final OfflineAuthManager authManager = new OfflineAuthManager(
                        new SharedPreferencesOfflineAuthStorage(this),
                        new KeystoreOuterWrap(), new AndroidAuthClock());
                final byte[] enrolmentDek = dek;
                FirstSyncCoordinator.PinEnroller pinEnroller =
                        new FirstSyncCoordinator.PinEnroller() {
                            @Override public boolean isEnrolled(String accountId) {
                                // Always (re-)enrol during setup: the user
                                // just signed in online and chose this PIN,
                                // and the PIN record must wrap the database
                                // DEK established above. A stale record
                                // wrapping a different DEK would orphan
                                // the encrypted database at unlock time.
                                return false;
                            }
                            @Override public void enrol(String accountId, String role,
                                                        String grantValidUntil)
                                    throws Exception {
                                authManager.enrolWithExistingDek(pin, accountId,
                                        RoleCategory.fromRoleName(role),
                                        System.currentTimeMillis(), enrolmentDek);
                            }
                        };
                // In-memory enabled flags for this attempt only; persisted
                // flags stay off until READY (see onFirstSyncResult).
                FirstSyncCoordinator coordinator = new FirstSyncCoordinator(
                        this, db,
                        new NativeSyncFlags(true, capabilities.featurePush, baseUrl),
                        new ProvisioningFlags(true),
                        client, wrapper, pinEnroller);
                attachProgress(coordinator, viewRef, applied, expected);
                String detectedAccountId = getIntent() == null ? null
                        : getIntent().getStringExtra(EXTRA_DETECTED_ACCOUNT_ID);
                FirstSyncCoordinator.Result result = sessionCookie != null
                        ? coordinator.provisionFromSession(sessionCookie,
                                installationId(), Build.MODEL, detectedAccountId)
                        : coordinator.provision(
                                email, password, installationId(), Build.MODEL);
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (sessionCookie != null && result != null
                            && result.sessionEnrolmentUnavailable) {
                        // Older server without enroll-session: honest
                        // one-time password confirmation. Nothing was
                        // stored or erased; READY/PIN/data untouched.
                        showSignIn(capabilities,
                                "Automatic setup from your online sign-in "
                                        + "is not available on the school "
                                        + "system yet. Confirm your password "
                                        + "once and choose an offline PIN; "
                                        + "your records then download to "
                                        + "this phone. You will not be "
                                        + "asked again on this phone.");
                        return;
                    }
                    onFirstSyncResult(result);
                });
            } catch (DatabaseKeyManager.KeyUnavailableException failure) {
                // Fail closed: key missing/corrupt or database unreadable.
                // Nothing was erased and no plaintext database was created.
                runOnUiThread(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    showCheckAgain("Offline records could not be opened",
                            "The encrypted offline database on this phone could "
                                    + "not be opened. Nothing was erased. "
                                    + "Please contact the school admin before "
                                    + "trying again.");
                });
            } finally {
                Arrays.fill(pin, '\0');
                if (dek != null) Arrays.fill(dek, (byte) 0);
                if (opened != null) opened.close();
            }
        });
    }

    private void onFirstSyncResult(FirstSyncCoordinator.Result result) {
        if (result != null && OfflineSetupPolicy.enableFlagsAfterEnrolment(result.ready)) {
            enableFlagsAndSchedule(result.accountId);
            showReady(result.accountId, result.role,
                    "Offline mode is ready on this device. Your records are "
                            + "downloaded; open the offline app to use them "
                            + "without internet. Sync runs automatically when a "
                            + "connection returns.");
            return;
        }
        // Not ready: flags stay off, nothing is presented as ready.
        String message = result == null || result.failureMessage == null
                ? "Offline setup did not finish. It can resume; nothing was erased."
                : result.failureMessage;
        showCheckAgain("Offline setup is not complete yet", message);
    }

    private void enableFlagsAndSchedule(String accountId) {
        NativeSyncFlags.enableAfterSuccessfulEnrolment(this);
        ProvisioningFlags.enableAfterSuccessfulEnrolment(this);
        ShellFlags.saveShellEnabled(this, true);
        com.mukuyujuniorschool.portal.reports.ReportFlags
                .enableAfterSuccessfulEnrolment(this, accountId);
        com.mukuyujuniorschool.portal.learners.LearnerFlags
                .enableAfterSuccessfulEnrolment(this);
        SyncScheduler.schedulePeriodic(this);
        SyncScheduler.scheduleSyncSoon(this);
    }

    // ------------------------------------------------------------------
    // Status screens
    // ------------------------------------------------------------------

    private void showStatusScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BrandTokens.PAPER);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        // Portal main: px-16 py-24, eyebrow + serif h1 + card.
        column.setPadding(dp(16), dp(24), dp(16), dp(24));
        column.addView(PortalUi.eyebrow(this, "OFFLINE MODE"));
        titleView = PortalUi.serifHeading(this, "", 30);
        PortalUi.topMargin(titleView, 4);
        column.addView(titleView);
        LinearLayout card = PortalUi.shadowCard(this);
        PortalUi.topMargin(card, 16);
        column.addView(card);

        statusView = PortalUi.muted(this, "");
        card.addView(statusView);

        progressView = new ProgressBar(this);
        progressView.setIndeterminateTintList(
                android.content.res.ColorStateList.valueOf(BrandTokens.INFO));
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        progressParams.topMargin = dp(16);
        progressView.setLayoutParams(progressParams);
        card.addView(progressView);

        primaryButton = PortalUi.primaryButton(this, "");
        card.addView(primaryButton);

        secondaryButton = PortalUi.secondaryButton(this, "");
        card.addView(secondaryButton);

        TextView licenceView = new TextView(this);
        licenceView.setTextSize(11);
        licenceView.setTextColor(BrandTokens.MUTED);
        licenceView.setTypeface(PortalUi.sans(this, 400));
        licenceView.setText(DatabaseKeyManager.LICENCE_NOTICE);
        LinearLayout.LayoutParams licenceParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        licenceParams.topMargin = dp(24);
        licenceView.setLayoutParams(licenceParams);
        column.addView(licenceView);

        scroll.addView(column);
        PortalUi.applySystemBarInsets(scroll);
        setContentView(scroll);
    }

    private void setStatus(String title, String message, boolean showProgress) {
        titleView.setText(title);
        statusView.setText(message);
        progressView.setVisibility(showProgress ? View.VISIBLE : View.GONE);
        titleView.setContentDescription(title + ". " + message);
    }

    private void showCheckAgain(String title, String message) {
        showStatusScreen();
        setStatus(title, message, false);
        primaryButton.setText("Check again");
        primaryButton.setContentDescription("Check offline enrolment again");
        primaryButton.setVisibility(View.VISIBLE);
        primaryButton.setOnClickListener(view -> checkAgain());
        secondaryButton.setText("Back to portal");
        secondaryButton.setOnClickListener(view -> finish());
    }

    private OfflineAuthManager authManager() {
        return new OfflineAuthManager(
                new SharedPreferencesOfflineAuthStorage(this),
                new KeystoreOuterWrap(),
                new AndroidAuthClock());
    }

    private void showReady(final String accountId, final String role, String message) {
        // READY was just verified for this enrolled device (online
        // sign-in / PIN enrolment / stored-token resume): cache the scoped
        // session so opening the shell, and later online<->offline
        // switches, never demand a separate offline password. Fails
        // closed inside establishSession if scope/window do not match.
        if (accountId != null) {
            authManager().establishSession(accountId, null, role);
        }
        showStatusScreen();
        setStatus("Offline mode ready", message, false);
        primaryButton.setText("Open offline app");
        primaryButton.setContentDescription("Open the native offline app");
        primaryButton.setVisibility(View.VISIBLE);
        primaryButton.setOnClickListener(view -> openShellHome(accountId, role));
        secondaryButton.setText("Back to portal");
        secondaryButton.setOnClickListener(view -> finish());
    }

    /**
     * Open the native shell, core tabs native. Lands on the route
     * the user was heading to when gated here, otherwise Overview
     * (portal home) -- never the first-sync surface: READY is the
     * end of setup, and landing on first-sync left Done looping
     * into setup (2026-12-20).
     */
    private void openShellHome(String accountId, String role) {
        Intent shell = new Intent(this, NativeShellActivity.class);
        if (accountId != null) shell.putExtra(NativeShellActivity.EXTRA_ACCOUNT_ID, accountId);
        if (role != null) shell.putExtra(NativeShellActivity.EXTRA_ROLE, role);
        shell.putExtra(NativeShellActivity.EXTRA_ROUTE, returnRoute());
        startActivity(shell);
    }

    private String installationId() {
        SharedPreferences preferences =
                getSharedPreferences(INSTALLATION_PREFS, MODE_PRIVATE);
        String existing = preferences.getString(INSTALLATION_ID_KEY, null);
        if (existing != null && !existing.isEmpty()) return existing;
        String created = UUID.randomUUID().toString();
        preferences.edit().putString(INSTALLATION_ID_KEY, created).apply();
        return created;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
