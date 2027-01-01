package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.KeyguardManager;
import android.app.ProgressDialog;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.provider.Settings;
import android.provider.MediaStore;
import android.webkit.WebView;
import android.webkit.WebResourceResponse;
import android.webkit.WebViewClient;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import androidx.webkit.ScriptHandler;
import androidx.webkit.UserAgentMetadata;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import androidx.core.content.FileProvider;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import android.net.http.SslError;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.util.Base64;
import android.util.Base64InputStream;
import android.webkit.MimeTypeMap;
import android.webkit.RenderProcessGoneDetail;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    private static final String PORTAL_URL = PortalOriginPolicy.PRIMARY_PORTAL_URL;
    // Ian 2026-12-28: purely online. Offline routing/sync/setup are
    // unreachable; downloads still save to phone Downloads/Mukuyu.
    static final boolean ONLINE_ONLY = true;
    private static final String DISPLAY_PREFS = "mukuyu_display_mode";
    // v2: retained only as a migration key. The Android portal intentionally
    // follows the website's desktop presentation and no longer stores a
    // phone-layout choice.
    private static final String KEY_DESKTOP_MODE = "desktop_mode_v2";
    private static final int REQUEST_OFFLINE_DEVICE_UNLOCK = 4107;
    private static final int REQUEST_PICK_FILES = 4101;
    private static final int REQUEST_SAVE_FILE = 4102;
    private static final int REQUEST_STORAGE_PERMISSION = 4103;
    private static final int REQUEST_NOTIFICATIONS_PERMISSION = 4104;
    private static final long MAX_GENERATED_FILE_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_DATA_URL_ENCODED_CHARS = 64 * 1024 * 1024;
    private static final int MAX_BLOB_CHUNK_BYTES = 256 * 1024;
    private static final long SNAPSHOT_AUTO_REFRESH_MS = 30L * 60L * 1000L;
    private static final long AUTO_REFRESH_CHECK_COOLDOWN_MS = 60L * 1000L;
    private static final String DESKTOP_USER_AGENT =
            PortalDesktopPolicy.DESKTOP_USER_AGENT;
    private static final String STATE_REQUESTED_ROUTE = "requested_portal_route";
    private static final String STATE_LAST_TRUSTED_URL = "last_trusted_portal_url";
    private static final String STATE_PENDING_DEEP_LINK = "pending_deep_link_url";
    private static final String INSTALLATION_PREFS = "mukuyu_android_installation";
    private static final String INSTALLATION_ID_KEY = "installation_id";

    private volatile WebView portalWebView;
    // Desktop refit bookkeeping (UI thread only): last width each
    // WebView was fitted to, and its document-start script handler
    // so the baked-in viewport width can be replaced on rotation.
    private final java.util.WeakHashMap<WebView, Integer>
            desktopRefitWidthDp = new java.util.WeakHashMap<>();
    private final java.util.WeakHashMap<WebView, ScriptHandler>
            desktopScriptHandlers = new java.util.WeakHashMap<>();
    private int desktopRecoveryStage;
    private volatile boolean desktopLayoutForced;
    private boolean forcedDesktopInstalled;
    // Container width (dp) the meta fit was last pinned for
    // (UI thread only); a width change re-pins once, height-only
    // changes (keyboard/insets) never touch the meta.
    private int lastForcedCanvasWidthPx;
    private boolean desktopVerifiedThisProcess;
    private long lastDesktopVerifyAt;
    // Renderer-death recovery bookkeeping (UI thread only): a
    // bounded streak so a page that kills its renderer cannot
    // recreate/flash in a loop.
    private int renderProcessGoneStreak;
    private long lastRenderProcessGoneAtMs;
    // True once the current portal WebView has committed a page
    // to screen. Gates the full-screen loading overlay so later
    // navigations/redirects do not flash it over the live page
    // (PortalDesktopPolicy.shouldShowLoadingOverlay). Reset when
    // the WebView is replaced after renderer death.
    private boolean portalPageCommittedVisible;
    private long blankWatchdogGeneration = -1L;
    private Runnable blankWatchdogRunnable;
    private long blankVisualCallbackGeneration = -1L;
    // One stable backdrop for window, container, WebView and
    // loading overlay: mismatched layers flashing navy/white/cream
    // between paints read as the screen switching on and off.
    private static final int STABLE_BACKGROUND = 0xFF0E2A4A;
    private boolean serviceWorkerClientInstalled;
    private static final java.util.concurrent.atomic.AtomicInteger
            desktopInterceptInvoked =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger
            desktopInterceptRewritten =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger
            desktopInterceptBailed =
            new java.util.concurrent.atomic.AtomicInteger();
    private volatile String portalBridgePageUrl;
    private WebView popupWebView;
    private FrameLayout popupShell;
    private FrameLayout webContainer;
    private View appRoot;
    private View topBar;
    private View offlinePanel;
    private View loadingOverlay;
    private TextView offlineMessage;
    private TextView connectionStatus;
    private ProgressBar loadingProgress;
    private volatile OfflineCacheStore offlineCacheStore;
    private String offlineDatabaseError;
    private final ExecutorService syncExecutor = Executors.newSingleThreadExecutor();
    // Startup/status checks must not queue behind a long sync (ANR fix).
    private final ExecutorService startupExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService downloadExecutor = Executors.newSingleThreadExecutor();
    private final Object blobTransferLock = new Object();
    private boolean syncInProgress;
    private ProgressDialog syncProgressDialog;
    private ValueCallback<Uri[]> filePathCallback;
    private File activeBlobFile;
    private OutputStream activeBlobOutput;
    private String activeBlobTransferId;
    private String activeBlobName;
    private String activeBlobMime;
    private long activeBlobExpectedBytes;
    private long activeBlobWrittenBytes;
    private long activeBlobWrittenAt;
    private Runnable activeBlobTransferTimeout;
    private File pendingBlobFile;
    private String pendingBlobMime;
    private String pendingBlobName;
    private String pendingInlineBlobUrl;
    private String pendingInlineBlobId;
    private String inlineBlobFetchId;
    private boolean dataDownloadPreparing;
    private long dataDownloadGeneration;
    private volatile long portalDocumentGeneration;
    private boolean fullscreen;
    private com.mukuyujuniorschool.portal.sync.ConnectivityWatcher connectivityWatcher;
    /** Last successfully loaded trusted portal URL: the route to restore on reconnect. */
    private volatile String lastTrustedPortalUrl;
    private static final String PORTAL_HOST_PREFS = "mukuyu_portal_host";
    private static final String KEY_LAST_TRUSTED_HOST = "last_trusted_host";
    /** Route key from "Open in school portal" (untrusted extra, allowlisted). */
    private String requestedPortalRoute;

    private String persistedPortalHost() {
        return getSharedPreferences(PORTAL_HOST_PREFS, MODE_PRIVATE)
                .getString(KEY_LAST_TRUSTED_HOST, null);
    }
    private boolean offlineFallbackOpened;
    /** Sanitized deep link queued while offline; loaded on reconnect. */
    private String pendingDeepLinkUrl;
    /** Reconnect restore in flight / already failed once (no loop). */
    private boolean reconnectRestorePending;
    private boolean reconnectRestoreFailed;
    /** Main-frame URL currently loading (SSL main vs subresource). */
    private volatile String mainFrameLoadingUrl;
    /** Last main-frame SSL panel shown (host+cause de-dupe). */
    private String lastSslPanelKey;
    /** One automatic retry per portal load failure (PortalFallbackPolicy). */
    private boolean portalMainFrameRetried;
    private boolean nativeOfflineRouteOpened;
    /** Account auto-init already fired for in this process (once each). */
    private volatile String autoInitTriggeredFor;
    // Offline setup must never interrupt portal use (video
    // 2026-12-23: setup screen replaced the portal seconds after
    // sign-in). First enrolment/resume is deferred until the
    // portal has been foreground and untouched for a while.
    private volatile long lastUserTouchAtMs;
    private volatile boolean activityForeground;
    private String pendingAutoInitAccountId;
    /** Latest account seen in a trusted login handoff. */
    private volatile String latestDetectedAccountId;
    // Anonymous Runnable (not a lambda): it re-posts itself, and a
    // field-initializer lambda referencing its own field is a
    // compile-time self-reference error. `this` here is the Runnable.
    private final Runnable deferredAutoInitSetup = new Runnable() {
        @Override public void run() {
            String accountId = pendingAutoInitAccountId;
            if (accountId == null || isFinishing() || isDestroyed()) return;
            if (!accountId.equals(latestDetectedAccountId)) {
                // Account switched while deferred: never open setup
                // for the stale account.
                pendingAutoInitAccountId = null;
                return;
            }
            long idleMs = android.os.SystemClock.elapsedRealtime()
                    - lastUserTouchAtMs;
            long waitMs = PortalDesktopPolicy
                    .offlineSetupDeferDelayMs(idleMs);
            if (!activityForeground || waitMs > 0) {
                updateHandler.postDelayed(this,
                        Math.max(15_000L, waitMs));
                return;
            }
            pendingAutoInitAccountId = null;
            // Re-decide at fire time: enrolment may have completed,
            // the account may have changed, or we may be offline now.
            autoInitTriggeredFor = null;
            maybeAutoInitOffline(accountId, true);
        }
    };
    private Button offlinePanelButton;
    private long lastDownloadId = -1L;
    private String lastDownloadName;
    private String lastDownloadMime;
    private Uri pendingCameraUri;
    private File pendingCameraFile;
    private View customView;
    private Bitmap videoPoster;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private BroadcastReceiver downloadReceiver;
    private String pendingDownloadUrl;
    private String pendingDownloadUserAgent;
    private String pendingDownloadDisposition;
    private String pendingDownloadMimeType;
    private long lastAutoSnapshotCheckAt;
    private long lastConnectionStatusCheckAt;
    private boolean periodicSyncScheduledThisProcess;
    private volatile String workspaceCacheNonce;
    private volatile long workspaceCacheNonceGeneration;
    private volatile long workspaceCacheNonceDocumentGeneration = -1L;
    private volatile String offlineEnrollmentFailureMessage;
    private volatile String downloadBridgeCapability;
    private UpdateManager updateManager;
    private final android.os.Handler updateHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable periodicUpdateCheck = new Runnable() {
        @Override public void run() {
            boolean online = isNetworkAvailable();
            if (online) {
                if (updateManager == null) updateManager = new UpdateManager(MainActivity.this);
                updateManager.autoUpdateIfAvailable();
            }
            updateHandler.postDelayed(this,
                    UpdaterUtils.autoUpdateCheckDelayMs(online));
        }
    };
    // Deferred non-essential startup work (see onStart). Named so
    // it can be de-duplicated and cancelled: the old anonymous
    // postDelayed stacked one copy per onStart (every return from
    // offline setup / file picker / unlock within 20s), none was
    // removed on stop, and all of them fired -- backgrounded or
    // not -- queueing duplicate sync scheduling on the single
    // startup executor ahead of status/failure-routing checks.
    private final Runnable deferredStartupWork = () -> {
        if (isFinishing() || isDestroyed()) return;
        if (!ONLINE_ONLY && isNetworkAvailable() && !startupExecutor.isShutdown()) {
            startupExecutor.execute(() ->
                OfflineSyncWorker.schedule(getApplicationContext()));
        }
        if (!ONLINE_ONLY) maybeAutoRefreshSnapshot();
    };

    private static final class SyncHttpException extends java.io.IOException {
        final int statusCode;

        SyncHttpException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // MainActivity is exported for https deep links to both portal
        // hosts. An external ACTION_VIEW intent may only carry its data
        // URL: strip every extra so another app cannot inject internal
        // extras. There is no use_native_portal / workspace-JSON extra
        // surface at all: the legacy workspace is cache-only and opens
        // only from an explicit panel tap + device credential.
        if (isExternalViewIntent(getIntent())) {
            Intent sanitized = new Intent(Intent.ACTION_VIEW, getIntent().getData());
            setIntent(sanitized);
        }
        String deepLinkUrl = portalDeepLinkUrl(getIntent());
        requestedPortalRoute = isExternalViewIntent(getIntent())
                || getIntent() == null ? null
                : getIntent().getStringExtra(
                        PortalRoutePolicy.EXTRA_PORTAL_ROUTE);
        if (savedInstanceState != null) {
            // Rotation/process-death restore: the requested route, the
            // canonical last-trusted URL and any queued deep link
            // survive instead of resetting to the primary host root.
            if (requestedPortalRoute == null) {
                requestedPortalRoute = savedInstanceState
                        .getString(STATE_REQUESTED_ROUTE);
            }
            lastTrustedPortalUrl = savedInstanceState
                    .getString(STATE_LAST_TRUSTED_URL);
            pendingDeepLinkUrl = savedInstanceState
                    .getString(STATE_PENDING_DEEP_LINK);
            if (deepLinkUrl == null) deepLinkUrl = pendingDeepLinkUrl;
        }
        // READY enrolment + no validated network: open the native
        // offline app (PIN unlock in OfflineSetupActivity), never a
        // WebView that can only fail without data bundles. This is
        // the cold-start/force-stop/reboot path.
        if (deepLinkUrl == null && isNetworkAvailable()) {
            // Link queued by an earlier offline cold start.
            deepLinkUrl = getSharedPreferences(DISPLAY_PREFS, MODE_PRIVATE)
                    .getString("pending_deep_link_url", null);
            if (deepLinkUrl != null) {
                getSharedPreferences(DISPLAY_PREFS, MODE_PRIVATE).edit()
                        .remove("pending_deep_link_url").apply();
            }
        }
        if (!ONLINE_ONLY && isEnrolledReady() && !isNetworkAvailable()
                && !(getIntent() != null && getIntent()
                        .getBooleanExtra("force_desktop_portal", false))) {
            // A portal deep link tapped offline must not block the
            // offline app: queue it durably, open downloaded
            // records now, load the link on the next online open.
            if (deepLinkUrl != null) {
                getSharedPreferences(DISPLAY_PREFS, MODE_PRIVATE).edit()
                        .putString("pending_deep_link_url", deepLinkUrl)
                        .apply();
            }
            startActivity(new Intent(this,
                    com.mukuyujuniorschool.portal.provisioning
                            .OfflineSetupActivity.class));
            finish();
            return;
        }
        getWindow().setStatusBarColor(BrandTokens.NAVY);
        getWindow().setNavigationBarColor(BrandTokens.NAVY);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        // ServiceWorkerClient must be set before any WebView is
        // created / SW active (Android docs); configuring it after
        // layout inflation left an already-active portal SW
        // bypassing the desktop intercept on install-over.
        installServiceWorkerDesktopIntercept();
        // Stable background from the first frame: the window theme
        // colour must not flash behind/around the WebView while it
        // paints, resizes to the desktop canvas or recovers.
        getWindow().setBackgroundDrawable(
                new ColorDrawable(STABLE_BACKGROUND));
        setContentView(R.layout.activity_main);

        appRoot = findViewById(R.id.app_root);
        webContainer = findViewById(R.id.web_container);
        portalWebView = findViewById(R.id.portal_webview);
        topBar = findViewById(R.id.top_bar);
        offlinePanel = findViewById(R.id.offline_panel);
        loadingOverlay = findViewById(R.id.loading_overlay);
        appRoot.setBackgroundColor(STABLE_BACKGROUND);
        webContainer.setBackgroundColor(STABLE_BACKGROUND);
        // Forced desktop canvas is larger than the container and
        // scaled down by transform; never clip it to the
        // container's untransformed bounds (cream blank below).
        webContainer.setClipChildren(false);
        webContainer.setClipToPadding(false);
        portalWebView.setBackgroundColor(STABLE_BACKGROUND);
        loadingOverlay.setBackgroundColor(STABLE_BACKGROUND);
        offlinePanel.setBackgroundColor(STABLE_BACKGROUND);
        // Refit forced desktop geometry on every container resize:
        // insets/keyboard/rotation changing container height after
        // geometry was computed left a cream blank strip below.
        // This is the ONLY container geometry listener: a second
        // one installed when forced layout first applied made
        // every resize refit (and re-log) twice. It reads the
        // current portalWebView, so renderer-death replacement
        // needs no re-install.
        webContainer.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, orr, ob) -> {
                    if (desktopLayoutForced && portalWebView != null
                            && PortalDesktopPolicy
                                .shouldRefitForContainerChange(
                                    orr - ol, ob - ot, r - l, b - t)) {
                        v.post(() -> {
                            if (desktopLayoutForced
                                    && portalWebView != null
                                    && !isFinishing() && !isDestroyed()) {
                                applyForcedDesktopGeometry(portalWebView);
                            }
                        });
                    }
                });
        offlineMessage = findViewById(R.id.offline_message);
        connectionStatus = findViewById(R.id.connection_status);
        loadingProgress = findViewById(R.id.loading_progress);
        offlineDatabaseError = getIntent() == null ? null : getIntent().getStringExtra("offline_database_error");
        // ANR round 2: opening Room (migration/integrity on first open
        // after an update, or when Splash was bypassed by a deep link)
        // must not block the main thread. Queued first on the startup
        // executor so later startup checks see the store; bridge/sync
        // threads can also create it lazily via storeOrCreate().
        if (!ONLINE_ONLY) startupExecutor.execute(() -> {
            try {
                storeOrCreate();
                offlineDatabaseError = null;
            } catch (Exception exception) {
                offlineDatabaseError = "The local database could not be opened. Existing local data was not erased.";
            }
        });
        // Migrate devices that previously selected the hidden phone layout.
        // Desktop mode is the app's canonical presentation so online and
        // native/offline routes do not silently disagree.
        getSharedPreferences(DISPLAY_PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_DESKTOP_MODE, true).apply();

        configureSystemBars();
        requestNotificationPermissionSafely();
        configureWebView(portalWebView, true);
        // If this device already proved the meta path fails, force the
        // 1080 layout BEFORE first load: no mobile->purge->resize
        // flashing sequence on every cold start.
        if (getSharedPreferences(DISPLAY_PREFS, MODE_PRIVATE)
                .getBoolean("desktop_layout_forced", false)) {
            desktopRecoveryStage = 2;
            forceDesktopLayoutWidth(portalWebView);
        }
        setupDownloadReceiver();

        // Fresh online format: slim header + bottom bar
        // Back/Home/Refresh/Updates/Downloads. No Sync/Offline.
        topBar.setVisibility(View.VISIBLE);
        setupOnlineBottomBar();
        findViewById(R.id.retry_button).setOnClickListener(v -> retryPortal());
        offlinePanelButton = findViewById(R.id.offline_panel_button);
        offlinePanelButton.setText("Saved downloads");
        offlinePanelButton.setOnClickListener(v ->
            startActivity(new Intent(this, DownloadsActivity.class)));
        connectionStatus.setOnClickListener(v -> showConnectionDetails());
        styleAppChrome();

        // Already-enrolled devices (flags enabled only after a verified
        // READY first sync) keep background sync scheduled across
        // restarts/updates. No-op while not enrolled.
        if (!ONLINE_ONLY && com.mukuyujuniorschool.portal.sync.NativeSyncFlags.fromContext(this)
                .engineEnabled()) {
            startupExecutor.execute(() ->
                com.mukuyujuniorschool.portal.sync.SyncScheduler
                    .schedulePeriodic(getApplicationContext()));
        }

        // Honour "Open in school portal" route (/portal?view=<key>)
        // on the last trusted host; cookies are per-host.
        String requestedPortalUrl = PortalRoutePolicy.portalUrlForRoute(
                requestedPortalRoute, null, lastTrustedPortalUrl,
                persistedPortalHost());
        String initialUrl = deepLinkUrl != null ? deepLinkUrl
                : requestedPortalUrl;
        String urlToLoad = ONLINE_ONLY
                ? (isNetworkAvailable()
                        ? (initialUrl != null ? initialUrl : PORTAL_URL)
                        : null)
                : (initialUrl != null && isNetworkAvailable()
                        ? initialUrl
                        : OfflineSupport.decidePortalUrl(this, offlineCacheStore,
                                initialUrl != null ? initialUrl : PORTAL_URL));
        if (urlToLoad == null) {
            if (deepLinkUrl != null) pendingDeepLinkUrl = deepLinkUrl;
            // Downloaded records auto-open offline (cached-session /
            // PIN gate inside); no setup-button panel first.
            // Legacy-only records keep the explicit-tap panel.
            if (!ONLINE_ONLY && isEnrolledReady()) {
                openNativeOfflineOrSetup();
            } else {
                showOfflineError(ONLINE_ONLY
                        ? "No internet connection. This app works purely "
                                + "online — connect and tap Try again. "
                                + "Downloads already saved stay on this phone."
                        : PortalFallbackPolicy.unreachableMessage(
                                isNetworkAvailable(), false));
            }
        } else if (initialUrl != null && isNetworkAvailable()) {
            portalWebView.loadUrl(urlToLoad);
        } else if (savedInstanceState != null) {
            if (portalWebView.restoreState(savedInstanceState) == null) portalWebView.loadUrl(urlToLoad);
        } else {
            portalWebView.loadUrl(urlToLoad);
        }
    }

    /** ANR fix: usable-snapshot decrypt/validate never on main thread. */
    private interface UsableCallback { void accept(boolean usable); }
    private void checkUsableOfflineAsync(UsableCallback callback) {
        // No overlay flash over a committed page while the usable
        // check runs; the failure routing that follows decides the
        // next screen (retry/panel/offline) itself.
        // (Panel-visible does not count here: the panel is already
        // the screen, covering it would itself flash.)
        final boolean showOverlay = PortalDesktopPolicy
                .shouldShowLoadingOverlay(portalPageCommittedVisible,
                        false);
        if (showOverlay && loadingOverlay != null) {
            loadingOverlay.setVisibility(View.VISIBLE);
        }
        if (startupExecutor.isShutdown()) { callback.accept(false); return; }
        startupExecutor.execute(() -> {
            boolean usable;
            try {
                usable = OfflineSupport.hasUsableOfflineData(storeOrCreate());
            } catch (Exception exception) {
                usable = false;
            }
            final boolean usableResult = usable;
            runOnUiThread(() -> {
                if (showOverlay && loadingOverlay != null) {
                    loadingOverlay.setVisibility(View.GONE);
                }
                if (!isFinishing() && !isDestroyed()) callback.accept(usableResult);
            });
        });
    }

    /** Background threads only: create the store off the main thread. */
    private OfflineCacheStore storeOrCreate() {
        OfflineCacheStore store = offlineCacheStore;
        if (store == null) {
            synchronized (this) {
                store = offlineCacheStore;
                if (store == null) {
                    store = new OfflineCacheStore(getApplicationContext());
                    offlineCacheStore = store;
                }
            }
        }
        return store;
    }

    /**
     * Legacy cached records always need the device credential,
     * whatever the network state: being online is not proof the
     * person holding the phone may open another account's records.
     */
    private boolean isOfflineDeviceUnlockRequired() {
        return true;
    }

    private void requestOfflineDeviceUnlock() {
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (keyguard == null || !keyguard.isKeyguardSecure()) {
            showOfflineUnlockUnavailable();
            return;
        }
        Intent unlock = keyguard.createConfirmDeviceCredentialIntent(
            "Verify your phone screen lock", "Confirm this phone's screen lock to open its cached school records offline.");
        if (unlock == null) {
            showOfflineUnlockUnavailable();
            return;
        }
        startActivityForResult(unlock, REQUEST_OFFLINE_DEVICE_UNLOCK);
    }

    private void showOfflineUnlockUnavailable() {
        new AlertDialog.Builder(this)
            .setTitle("Offline unlock is not configured")
            .setMessage("Set a secure screen lock on this phone before opening cached school records without internet.")
            .setPositiveButton("Close", (dialog, which) -> finish())
            .setOnCancelListener(dialog -> finish())
            .show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        boolean external = isExternalViewIntent(intent);
        if (external) {
            intent = new Intent(Intent.ACTION_VIEW, intent.getData());
        }
        setIntent(intent);
        // A fresh explicit request resets the failure bookkeeping so
        // it gets its own retry/panel decision.
        portalMainFrameRetried = false;
        nativeOfflineRouteOpened = false;
        offlineFallbackOpened = false;
        reconnectRestoreFailed = false;
        lastSslPanelKey = null;
        String deepLinkUrl = portalDeepLinkUrl(intent);
        if (deepLinkUrl == null && !external) {
            // "Open in school portal" while MainActivity already runs
            // (singleTop): honour the requested route on the current /
            // last trusted / persisted host.
            String route = intent.getStringExtra(
                    PortalRoutePolicy.EXTRA_PORTAL_ROUTE);
            if (route != null) requestedPortalRoute = route;
            String routeUrl = PortalRoutePolicy.portalUrlForRoute(
                    requestedPortalRoute,
                    portalWebView == null ? null : portalWebView.getUrl(),
                    lastTrustedPortalUrl,
                    persistedPortalHost());
            if (routeUrl == null) {
                showIntentFeedback(
                        "That portal section is not available in the app.");
                return;
            }
            if (!isNetworkAvailable()) {
                // Queue the route for reconnect and say so; never
                // silently drop it or auto-open offline records.
                showIntentFeedback("You are offline. That portal section "
                        + "will open when the connection returns.");
                if (offlinePanel != null) {
                    showOfflineError(PortalFallbackPolicy
                            .unreachableMessage(false, isEnrolledReady()));
                }
                return;
            }
            if (portalWebView == null) {
                Intent relaunch = new Intent(this, MainActivity.class);
                relaunch.putExtra(PortalRoutePolicy.EXTRA_PORTAL_ROUTE,
                        requestedPortalRoute);
                startActivity(relaunch);
                finish();
                return;
            }
            closeLoginPopup();
            if (offlinePanel != null) offlinePanel.setVisibility(View.GONE);
            portalWebView.setVisibility(View.VISIBLE);
            portalWebView.loadUrl(routeUrl);
            return;
        }
        if (deepLinkUrl == null) {
            // External link that is not a sanitized portal page.
            showIntentFeedback(
                    "That link is not a school portal page and was not opened.");
            return;
        }
        if (!isNetworkAvailable()) {
            pendingDeepLinkUrl = deepLinkUrl;
            showIntentFeedback("You are offline. That portal link will "
                    + "open when the connection returns.");
            if (offlinePanel != null) {
                showOfflineError(PortalFallbackPolicy
                        .unreachableMessage(false, isEnrolledReady()));
            }
            return;
        }
        if (portalWebView == null) {
            // This instance has no WebView yet; relaunch so the
            // tapped portal page still opens.
            Intent relaunch = new Intent(this, MainActivity.class);
            relaunch.setAction(Intent.ACTION_VIEW);
            relaunch.setData(Uri.parse(deepLinkUrl));
            startActivity(relaunch);
            finish();
            return;
        }
        pendingDeepLinkUrl = null;
        closeLoginPopup();
        if (offlinePanel != null) offlinePanel.setVisibility(View.GONE);
        portalWebView.setVisibility(View.VISIBLE);
        portalWebView.loadUrl(deepLinkUrl);
    }

    /** Visible feedback for an intent decision (never silent). */
    private void showIntentFeedback(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private static boolean isExternalViewIntent(Intent intent) {
        return intent != null && Intent.ACTION_VIEW.equals(intent.getAction())
                && intent.getData() != null;
    }

    /**
     * Sanitized https deep link to either portal host, else null.
     * Only "/" and "/portal?view=<allowlisted>" survive; other paths,
     * query parameters and fragments are dropped
     * (PortalRoutePolicy.sanitizeDeepLink).
     */
    private static String portalDeepLinkUrl(Intent intent) {
        if (!isExternalViewIntent(intent)) return null;
        String url = intent.getData().toString();
        String sanitized = PortalRoutePolicy.sanitizeDeepLink(url);
        if (sanitized != null) return sanitized;
        String upgraded = PortalOriginPolicy.upgradePortalHttpUrl(url);
        return upgraded == null ? null
                : PortalRoutePolicy.sanitizeDeepLink(upgraded);
    }

    private int getColorCompat(int colorId) {
        return getResources().getColor(colorId);
    }

    /** Portal type on the app chrome + offline/loading panels. */
    private void styleAppChrome() {
        Button retry = findViewById(R.id.retry_button);
        if (retry != null) PortalUi.restyleButton(retry, true);
        if (offlinePanelButton != null) {
            PortalUi.restyleButton(offlinePanelButton, false);
        }
        if (offlineMessage != null) {
            PortalUi.restyleText(offlineMessage, 14, 400,
                    BrandTokens.BRASS_SOFT, false);
        }
    }

    private void configureSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarContrastEnforced(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        appRoot.setOnApplyWindowInsetsListener((view, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            int imeBottom = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = safe.left;
                top = safe.top;
                right = safe.right;
                bottom = safe.bottom;
                // decorFitsSystemWindows=false: the window is not
                // resized for the keyboard, so pad for the IME
                // inset ourselves or it covers the login form /
                // marks inputs at the bottom (PortalDesktopPolicy).
                imeBottom = insets.getInsets(
                        WindowInsets.Type.ime()).bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, fullscreen ? 0 : top, right,
                    PortalDesktopPolicy.bottomInsetPx(
                            fullscreen ? 0 : bottom, imeBottom));
            return insets;
        });
        appRoot.requestApplyInsets();
    }

    private void configureWebView(WebView view, boolean mainWindow) {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccess(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        // COMPATIBILITY (not ALWAYS_ALLOW): https portal may embed
        // http video/media; NEVER_ALLOW left those players grey/blank.
        // Scripts/frames stay blocked by compatibility rules.
        settings.setMixedContentMode(
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setMediaPlaybackRequiresUserGesture(false);
        // NO explicit hardware layer: forced desktop geometry sizes
        // this view at canvas-width x density by containerHeight/scale
        // (e.g. ~3360x7500px on a Redmi). An explicit layer forces
        // an offscreen texture of that full size, exceeding common
        // GPU texture limits and leaving grey/blank tiles after
        // desktop load. The window is hardware-accelerated and
        // WebView rasters its visible tiles itself; the view scale
        // transform then composites at display size.
        view.setLayerType(View.LAYER_TYPE_NONE, null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setRendererPriorityPolicy(
                    WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }
        // Render the real desktop portal exactly as on a computer, with
        // pinch zoom for the wide canvas. The Android app intentionally
        // does not switch to the site's phone breakpoint.
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(
                PortalDesktopPolicy.desktopLoadWithOverviewMode());
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        // No text autosizing: it reflows the desktop canvas like a
        // phone page. NORMAL keeps the 1080 layout as served.
        settings.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        // Algorithmic darkening OFF: the portal ships its own
        // burgundy/cream/navy palette. On a dark-theme phone the
        // WebView otherwise auto-darkens it, and the inversion
        // repaints (cream<->dark) as pages load/resize -- part of
        // the reported screen flashing on and off, plus extra
        // renderer work on a low-end phone.
        if (WebViewFeature.isFeatureSupported(
                WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(
                    settings, false);
        }
        // Fit the whole 1080 desktop canvas to this screen from the
        // first load; 0/default left a phone-width visual viewport.
        applyDesktopInitialScale(view);
        // Refit whenever the laid-out width actually changes
        // (rotation, split-screen, fold): onConfigurationChanged
        // fires before the new layout, so reading the width there
        // would pin the pre-rotation initial-scale. Height-only
        // changes (keyboard) are ignored.
        view.addOnLayoutChangeListener(
                (v, left, top, right, bottom,
                        oldLeft, oldTop, oldRight, oldBottom) -> {
                    if (right - left != oldRight - oldLeft
                            && right - left > 0) {
                        postDesktopRefit(view);
                    }
                });
        applyUserAgent(settings);
        installDesktopDocumentStartScript(view);
        installServiceWorkerDesktopIntercept();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.setSafeBrowsingEnabled(true);
            // Keep the renderer at important priority and do not
            // waive it when off-screen: the forced desktop canvas
            // is a large raster surface and a deprioritised renderer
            // leaves grey unpainted tiles while scrolling Overview.
            view.setRendererPriorityPolicy(
                    WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }
        // No explicit hardware layer: a LAYER_TYPE_HARDWARE layer
        // would raster the whole unscaled canvas into one texture.
        // WebView's own compositor tiles are the cheap path.
        // Stable portal backdrop, same colour as window/container/
        // overlay, never a white flash before the page paints.
        view.setBackgroundColor(STABLE_BACKGROUND);
        view.setWebViewClient(new PortalWebViewClient());
        view.setWebChromeClient(createChromeClient(mainWindow));
        if (mainWindow) {
            view.addJavascriptInterface(new BlobDownloadBridge(), "MukuyuDownloads");
            view.setOnLongClickListener(v -> showLinkContextMenu(view));
        }
        // Popups (target=_blank / window.open report previews) need the
        // same download handling as the main window; without a listener
        // their PDF/CSV downloads silently did nothing.
        view.setDownloadListener(createDownloadListener(view));
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookies.setAcceptThirdPartyCookies(view, true);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WebView.startSafeBrowsing(this, success -> { });
        }
    }

    private WebChromeClient createChromeClient(boolean mainWindow) {
        return new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int progress) {
                if (!mainWindow) return;
                loadingProgress.setProgress(progress);
                loadingProgress.setVisibility(progress < 100 ? View.VISIBLE : View.INVISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    startActivityForResult(buildFileChooserIntent(params), REQUEST_PICK_FILES);
                } catch (Exception exception) {
                    ValueCallback<Uri[]> failedCallback = filePathCallback;
                    filePathCallback = null;
                    clearPendingCameraCapture(true);
                    if (failedCallback != null) failedCallback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this, "No file picker is available on this device.", Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                // Allow window.open() after an async fetch too (report
                // previews do this; requiring a gesture made them fail
                // silently). The popup client still restricts hosts.
                if (!mainWindow) return false;
                if (popupWebView != null) closeLoginPopup();
                WebView popup = createLoginPopup();
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }

            @Override
            public void onCloseWindow(WebView window) {
                closeLoginPopup();
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message == null ? "" : message)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> result.confirm())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message == null ? "" : message)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> result.confirm())
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                EditText input = new EditText(MainActivity.this);
                input.setText(defaultValue == null ? "" : defaultValue);
                new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message == null ? "" : message)
                    .setView(input)
                    .setPositiveButton(android.R.string.ok,
                        (dialog, which) -> result.confirm(input.getText().toString()))
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
                return true;
            }

            @Override
            public Bitmap getDefaultVideoPoster() {
                // Default grey poster = reported grey blank video.
                // Cached: Chromium asks per video element.
                if (videoPoster == null) {
                    videoPoster = Bitmap.createBitmap(1, 1,
                            Bitmap.Config.ARGB_8888);
                    videoPoster.eraseColor(Color.BLACK);
                }
                return videoPoster;
            }

            @Override
            public View getVideoLoadingProgressView() {
                ProgressBar spinner = new ProgressBar(MainActivity.this);
                FrameLayout wrap = new FrameLayout(MainActivity.this);
                wrap.setBackgroundColor(Color.BLACK);
                wrap.addView(spinner, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER));
                return wrap;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                // Stop painting the portal (and its video element)
                // underneath the fullscreen surface: double raster
                // on a low-end GPU greyed/stuttered fullscreen video.
                if (portalWebView != null) {
                    portalWebView.setVisibility(View.INVISIBLE);
                }
                view.setBackgroundColor(Color.BLACK);
                view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                webContainer.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                setFullscreen(true);
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }
        };
    }

    private WebView createLoginPopup() {
        popupShell = new FrameLayout(this);
        popupShell.setBackgroundColor(BrandTokens.PAPER);
        popupShell.setElevation(12f);
        LinearLayout popupColumn = new LinearLayout(this);
        popupColumn.setOrientation(LinearLayout.VERTICAL);
        popupColumn.setBackgroundColor(BrandTokens.PAPER);
        LinearLayout popupHeader = new LinearLayout(this);
        popupHeader.setGravity(Gravity.CENTER_VERTICAL);
        // Portal header pattern: card bg, px-16 py-12, serif title,
        // ghost close button.
        popupHeader.setPadding(dp(16), dp(12), dp(16), dp(12));
        popupHeader.setBackgroundColor(BrandTokens.CARD);
        TextView title = PortalUi.serifHeading(this,
                "Secure sign-in / new page", 20);
        popupHeader.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button close = PortalUi.secondaryButton(this, "Close");
        LinearLayout.LayoutParams closeParams =
                new LinearLayout.LayoutParams(dp(88), dp(44));
        closeParams.topMargin = 0;
        closeParams.leftMargin = dp(8);
        popupHeader.addView(close, closeParams);
        popupColumn.addView(popupHeader);
        popupWebView = new WebView(this);
        configureWebView(popupWebView, false);
        popupColumn.addView(popupWebView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        popupShell.addView(popupColumn, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        webContainer.addView(popupShell, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        close.setOnClickListener(v -> closeLoginPopup());
        return popupWebView;
    }

    private void closeLoginPopup() {
        closeLoginPopup(false);
    }

    private void closeLoginPopup(boolean rendererGone) {
        if (popupWebView != null) {
            removeDesktopDocumentStartScript(popupWebView);
            desktopRefitWidthDp.remove(popupWebView);
            if (!rendererGone) {
                popupWebView.stopLoading();
                popupWebView.loadUrl("about:blank");
            }
            // A dead renderer must only be destroyed: stopLoading/
            // loadUrl on it can crash the app process.
            popupWebView.destroy();
            popupWebView = null;
        }
        if (popupShell != null) {
            webContainer.removeView(popupShell);
            popupShell = null;
        }
    }

    private final class PortalWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return routeNavigation(view, request.getUrl());
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return routeNavigation(view, Uri.parse(url));
        }

        private boolean routeNavigation(WebView view, Uri uri) {
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String url = uri.toString();
            if (isTrustedUrl(url)
                    || (view == popupWebView && PortalOriginPolicy.isTrustedPopupAuthUrl(url))) {
                applyDesktopInitialScale(view);
                return false;
            }
            if ("blob".equals(scheme) || "data".equals(scheme)) {
                // window.open(blobUrl) / a plain blob or data link (no
                // download attribute) used to be swallowed, leaving a
                // blank popup. Save it like a generated download.
                handleGeneratedUrlNavigation(view, url);
                return true;
            }
            if ("mailto".equals(scheme) || "tel".equals(scheme) || "sms".equals(scheme)
                    || "geo".equals(scheme) || "whatsapp".equals(scheme)
                    || "market".equals(scheme)) {
                openExternal(uri);
                return true;
            }
            if ("intent".equals(scheme)) {
                openIntentUri(url);
                return true;
            }
            if ("http".equals(scheme)) {
                String upgraded = PortalOriginPolicy.upgradePortalHttpUrl(url);
                if (upgraded != null) {
                    view.loadUrl(upgraded);
                } else {
                    Toast.makeText(MainActivity.this, "An insecure HTTP link was blocked. Only HTTPS links are allowed.", Toast.LENGTH_LONG).show();
                }
                return true;
            }
            if ("https".equals(scheme)) {
                openExternal(uri);
                // An external page opened from a popup leaves a blank
                // popup shell behind; close it.
                if (view == popupWebView) closeLoginPopup();
                return true;
            }
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(
                WebView view, WebResourceRequest request) {
            WebResourceResponse desktop = interceptDesktopHtml(view, request, false);
            return desktop != null ? desktop
                    : super.shouldInterceptRequest(view, request);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            // Desktop canvas from first paint: waiting for
            // onPageFinished laid login out at phone width first,
            // then reflowed (mobile-looking login, clipped form).
            if (isTrustedUrl(url)) {
                applyResponsiveViewport(view);
                // Kill splash animation/backdrop cost BEFORE first
                // paint, not at onPageFinished after the heavy
                // animated splash has already run (video).
                injectNativeAndroidPresentation(view);
            }
            if (view == portalWebView) {
                mainFrameLoadingUrl = url;
                portalBridgePageUrl = url;
                downloadBridgeCapability = null;
                workspaceCacheNonce = null;
                workspaceCacheNonceDocumentGeneration = -1L;
                portalDocumentGeneration++;
                synchronized (blobTransferLock) {
                    clearActiveBlobTransferLocked(true);
                    pendingInlineBlobUrl = null;
                    pendingInlineBlobId = null;
                    inlineBlobFetchId = null;
                    dataDownloadPreparing = false;
                    dataDownloadGeneration = portalDocumentGeneration;
                }
                offlineFallbackOpened = false;
                portalWebView.setVisibility(View.VISIBLE);
                loadingProgress.setVisibility(View.VISIBLE);
                // Overlay only with no committed page to preserve
                // (or returning from the offline panel): showing
                // the navy splash on every navigation/redirect and
                // dropping it at commit-visible flashed the screen
                // on and off. The progress bar alone signals later
                // loads over the still-visible page.
                if (PortalDesktopPolicy.shouldShowLoadingOverlay(
                        portalPageCommittedVisible,
                        offlinePanel.getVisibility() == View.VISIBLE)) {
                    loadingOverlay.setVisibility(View.VISIBLE);
                }
                offlinePanel.setVisibility(View.GONE);
                startBlankPageWatchdog(view);
            }
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            // First paint reached: drop the loading overlay now, not
            // after every subresource (onPageFinished), and re-pin
            // the desktop viewport: SPA head replacement between
            // started and commit-visible must not leave a phone-width
            // first paint.
            if (isTrustedUrl(url)) {
                applyResponsiveViewport(view);
                injectNativeAndroidPresentation(view);
            }
            if (view == portalWebView) {
                if (desktopLayoutForced) {
                    applyForcedDesktopGeometry(view);
                }
                // Commit-visible can be only the grey portal
                // background. Keep splash until visual state +
                // meaningful DOM prove content (watchdog bounds it).
                startBlankPageWatchdog(view, 0L);
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view != portalWebView && isTrustedUrl(url)) {
                // Sign-in popups get the same desktop canvas.
                applyResponsiveViewport(view);
            }
            if (view == portalWebView && isTrustedUrl(url) && isTrustedUrl(view.getUrl())) {
                // Remember only the canonical form ("/" or
                // "/portal?view=<allowlisted>"): sign-in bounces and
                // smuggled query/fragment state never become the
                // reconnect/retry target.
                String canonical =
                        PortalRoutePolicy.canonicalLastTrustedUrl(url);
                if (canonical != null) lastTrustedPortalUrl = canonical;
                mainFrameLoadingUrl = null;
                reconnectRestorePending = false;
                reconnectRestoreFailed = false;
                lastSslPanelKey = null;
                if (url.equals(pendingDeepLinkUrl)) {
                    pendingDeepLinkUrl = null;
                }
                // The requested route has loaded: forget it so a
                // later Retry restores the page the user is actually
                // on instead of jumping back to this stale route. A
                // sign-in bounce or different view does not clear it
                // (PortalRoutePolicy.routeFulfilledByUrl), so Retry
                // can still restore the route after sign-in.
                if (PortalRoutePolicy.routeFulfilledByUrl(
                        requestedPortalRoute, url)) {
                    requestedPortalRoute = null;
                }
                String trustedHost = PortalRoutePolicy.hostOfTrustedUrl(
                        lastTrustedPortalUrl == null ? url
                                : lastTrustedPortalUrl);
                if (trustedHost != null) {
                    getSharedPreferences(PORTAL_HOST_PREFS, MODE_PRIVATE)
                            .edit().putString(KEY_LAST_TRUSTED_HOST,
                                    trustedHost).apply();
                }
                portalMainFrameRetried = false;
                nativeOfflineRouteOpened = false;
                portalWebView.setVisibility(View.VISIBLE);
                if (downloadBridgeCapability == null) downloadBridgeCapability = UUID.randomUUID().toString();
                loadingProgress.setVisibility(View.INVISIBLE);
                checkMeaningfulPortalContent(view,
                        portalDocumentGeneration, 0);
                offlinePanel.setVisibility(View.GONE);
                applyResponsiveViewport(view);
                verifyDesktopInnerWidth(view, url);
                view.evaluateJavascript(
                        PortalDesktopPolicy.loginFormVisibilityScript(), null);
                view.evaluateJavascript(
                        PortalDesktopPolicy.videoInlineScript(), null);
                injectNativeAndroidPresentation(view);
                injectBlobDownloadHook(view);
                injectUpdatesDrawerTab(view);
                injectWorkspaceCacheBridge(view);
            }
        }

        /**
         * Renderer process died (OOM/crash under the forced
         * 1080px canvas on a low-end phone). Returning false --
         * the default when unhandled -- kills the whole app,
         * which presented as "App not responding" then a blank/
         * flashing restart. Handle it: destroy the dead WebView
         * and recreate a fresh one on the same route (bounded,
         * see handleRenderProcessGone).
         */
        @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
        @Override
        public boolean onRenderProcessGone(WebView view,
                RenderProcessGoneDetail detail) {
            return handleRenderProcessGone(view,
                    detail != null && detail.didCrash());
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (view == portalWebView && request.isForMainFrame()) {
                handlePortalLoadFailure(
                        distinctFailureMessage(error == null ? 0
                                : error.getErrorCode(), 0),
                        request.getUrl() == null ? null
                                : request.getUrl().toString(),
                        PortalFallbackPolicy.FailureKind.NETWORK);
            }
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse response) {
            if (view == portalWebView && request.isForMainFrame() && response.getStatusCode() >= 400) {
                handlePortalLoadFailure(
                        response.getStatusCode() == 401
                                        || response.getStatusCode() == 403
                                        || response.getStatusCode() >= 500
                                ? distinctFailureMessage(0,
                                        response.getStatusCode())
                                : PortalFallbackPolicy.httpErrorMessage(
                                        response.getStatusCode(),
                                        isNetworkAvailable(),
                                        isEnrolledReady()),
                        request.getUrl() == null ? null
                                : request.getUrl().toString(),
                        PortalFallbackPolicy.kindForHttpStatus(
                                response.getStatusCode()));
            }
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            // Cancel ALWAYS: never proceed on an unverified
            // connection, main frame, popup or subresource.
            handler.cancel();
            String errorUrl = error == null ? null : error.getUrl();
            boolean popup = view != null && view == popupWebView;
            boolean mainFrame = view == portalWebView
                    && errorUrl != null
                    && errorUrl.equals(mainFrameLoadingUrl);
            String key = PortalFallbackPolicy.sslFailureKey(errorUrl,
                    error == null ? 0 : error.getPrimaryError());
            PortalFallbackPolicy.SslAction action =
                    PortalFallbackPolicy.sslAction(popup, mainFrame, key,
                            lastSslPanelKey);
            switch (action) {
                case CLOSE_POPUP_WITH_MESSAGE:
                    closeLoginPopup();
                    Toast.makeText(MainActivity.this,
                            PortalFallbackPolicy.sslErrorMessage(
                                    isEnrolledReady()),
                            Toast.LENGTH_LONG).show();
                    break;
                case SHOW_MAIN_PANEL:
                    lastSslPanelKey = key;
                    // Never auto-retry or auto-open offline on SSL.
                    handlePortalLoadFailure(
                            PortalFallbackPolicy.sslErrorMessage(
                                    isEnrolledReady()),
                            errorUrl,
                            PortalFallbackPolicy.FailureKind.SSL);
                    break;
                case STAY_ON_PAGE:
                case SUPPRESS_DUPLICATE:
                default:
                    // Subresource cancelled; the page stays. A repeat
                    // of the same host+cause stays silent.
                    break;
            }
        }

    }

    /** Bounded grey-blank watchdog for the current document. */
    private void startBlankPageWatchdog(WebView view) {
        startBlankPageWatchdog(view, 750L);
    }

    private void startBlankPageWatchdog(WebView view, long delayMs) {
        long generation = portalDocumentGeneration;
        // One chain per document: a commit-visible check replaces
        // the page-started poll instead of running a second chain
        // that keeps evaluating JS after content already painted.
        scheduleBlankPageCheck(view, generation, 0, delayMs);
    }

    private void scheduleBlankPageCheck(WebView view,
            long generation, int attempt, long delayMs) {
        clearBlankPageWatchdog();
        blankWatchdogGeneration = generation;
        blankWatchdogRunnable = () ->
                checkMeaningfulPortalContent(view, generation, attempt);
        updateHandler.postDelayed(blankWatchdogRunnable, delayMs);
    }

    /** Stop polling: content painted, panel shown, or destroyed. */
    private void clearBlankPageWatchdog() {
        if (blankWatchdogRunnable != null) {
            updateHandler.removeCallbacks(blankWatchdogRunnable);
            blankWatchdogRunnable = null;
        }
        blankWatchdogGeneration = -1L;
    }

    private void clearBlankPageWatchdog(long generation) {
        if (blankWatchdogGeneration == generation) {
            clearBlankPageWatchdog();
        }
    }

    private void checkMeaningfulPortalContent(final WebView view,
            final long generation, final int attempt) {
        if (isFinishing() || isDestroyed() || view != portalWebView
                || generation != portalDocumentGeneration
                || offlinePanel.getVisibility() == View.VISIBLE) {
            clearBlankPageWatchdog(generation);
            return;
        }
        view.evaluateJavascript(
                PortalDesktopPolicy.meaningfulContentScript(), value -> {
            if (isFinishing() || isDestroyed()
                    || view != portalWebView
                    || generation != portalDocumentGeneration) return;
            int text = 0;
            int elements = 0;
            try {
                org.json.JSONObject json = new org.json.JSONObject(
                        new org.json.JSONTokener(String.valueOf(value))
                                .nextValue().toString());
                text = json.optInt("text", 0);
                elements = json.optInt("elements", 0);
            } catch (Exception ignored) { }
            if (PortalDesktopPolicy.shouldForceHideLoadingOverlay(
                    attempt, text, elements)) {
                // Meaningful DOM for the whole bounded watchdog but
                // the visual-state callback never landed: drop the
                // splash instead of polling JS forever over a
                // painted page.
                blankVisualCallbackGeneration = -1L;
                portalPageCommittedVisible = true;
                loadingOverlay.setVisibility(View.GONE);
                clearBlankPageWatchdog(generation);
                if (PortalDesktopPolicy
                        .shouldPersistForcedDesktopLayout(
                                desktopLayoutForced, true)) {
                    getSharedPreferences(DISPLAY_PREFS,
                            MODE_PRIVATE).edit().putBoolean(
                            "desktop_layout_forced", true).apply();
                }
                return;
            }
            if (PortalDesktopPolicy.shouldHideLoadingOverlay(
                    true, text, elements)) {
                // DOM is meaningful; still wait for Chromium to
                // report that visual state ready to draw before
                // dropping the splash over a grey raster.
                if (blankVisualCallbackGeneration == generation) {
                    scheduleBlankPageCheck(view, generation,
                            attempt + 1, 1500L);
                    return;
                }
                blankVisualCallbackGeneration = generation;
                view.postVisualStateCallback(generation,
                        new WebView.VisualStateCallback() {
                    @Override public void onComplete(long requestId) {
                        if (blankVisualCallbackGeneration == requestId) {
                            blankVisualCallbackGeneration = -1L;
                        }
                        if (isFinishing() || isDestroyed()
                                || view != portalWebView
                                || requestId != portalDocumentGeneration) {
                            return;
                        }
                        portalPageCommittedVisible = true;
                        loadingOverlay.setVisibility(View.GONE);
                        clearBlankPageWatchdog(requestId);
                        // Only now -- meaningful content actually
                        // painted in the forced canvas -- may the
                        // forced layout persist across cold starts.
                        if (PortalDesktopPolicy
                                .shouldPersistForcedDesktopLayout(
                                        desktopLayoutForced, true)) {
                            getSharedPreferences(DISPLAY_PREFS,
                                    MODE_PRIVATE).edit().putBoolean(
                                    "desktop_layout_forced", true)
                                    .apply();
                        }
                    }
                });
                // If the visual callback never lands, the watchdog
                // re-checks (bounded) instead of stranding the
                // splash; a landed paint clears it above.
                scheduleBlankPageCheck(view, generation, attempt + 1,
                        1500L);
                return;
            }
            if (PortalDesktopPolicy.shouldRollbackForcedDesktopLayout(
                    PortalDesktopPolicy.blankPageWatchdogExpired(attempt),
                    false)) {
                clearBlankPageWatchdog(generation);
                // A forced canvas that only ever paints grey must
                // not trap the next cold start: unpersist it so
                // the meta path gets a fresh chance.
                getSharedPreferences(DISPLAY_PREFS, MODE_PRIVATE)
                        .edit().remove("desktop_layout_forced").apply();
                android.util.Log.w("MukuyuWebView",
                        "Blank portal watchdog expired text=" + text
                                + " elements=" + elements);
                showOfflineError("The portal display stayed blank. "
                        + "Tap Retry to load it again; your saved "
                        + "offline changes were not erased.");
                return;
            }
            scheduleBlankPageCheck(view, generation, attempt + 1,
                    750L);
        });
    }

    /**
     * onRenderProcessGone recovery. Always returns true (handled):
     * false would let Android kill the app process. The dead
     * WebView is destroyed without touching its renderer again
     * and replaced in place -- same container slot, stable
     * background, desktop configuration and forced geometry --
     * then the canonical trusted route reloads. Recreation is
     * bounded by PortalDesktopPolicy: repeated renderer deaths
     * in a short window stop auto-reloading and show the honest
     * panel (manual Retry/Home still work on the fresh WebView)
     * instead of flashing recreate/load/die in a loop.
     */
    private boolean handleRenderProcessGone(WebView view,
            boolean didCrash) {
        if (view == null) return true;
        if (view == popupWebView) {
            closeLoginPopup(true);
            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(this,
                        "That page closed unexpectedly. "
                                + "Please open it again.",
                        Toast.LENGTH_LONG).show();
            }
            return true;
        }
        if (view != portalWebView || webContainer == null
                || isFinishing() || isDestroyed()) {
            destroyDeadWebView(view);
            return true;
        }
        long now = SystemClock.elapsedRealtime();
        long sincePrevious = lastRenderProcessGoneAtMs == 0L
                ? Long.MAX_VALUE : now - lastRenderProcessGoneAtMs;
        renderProcessGoneStreak = PortalDesktopPolicy
                .renderProcessGoneStreak(renderProcessGoneStreak,
                        sincePrevious);
        lastRenderProcessGoneAtMs = now;
        boolean recreate = PortalDesktopPolicy
                .shouldRecreateAfterRenderProcessGone(
                        renderProcessGoneStreak);
        android.util.Log.w("MukuyuWebView",
                "Render process gone crash=" + didCrash
                        + " streak=" + renderProcessGoneStreak
                        + " recreate=" + recreate);
        // Restore only the canonical trusted route: never replay
        // a raw current URL (auth bounce / smuggled query state).
        String currentUrl = null;
        try {
            currentUrl = view.getUrl();
        } catch (Exception ignored) {
            // Dead renderer: fall through to last trusted route.
        }
        String canonical =
                PortalRoutePolicy.canonicalLastTrustedUrl(currentUrl);
        String restoreUrl = canonical != null ? canonical
                : PortalRoutePolicy.retryUrl(null,
                        lastTrustedPortalUrl, requestedPortalRoute,
                        persistedPortalHost());
        if (customView != null) hideCustomView();
        int index = webContainer.indexOfChild(view);
        ViewGroup.LayoutParams oldParams = view.getLayoutParams();
        destroyDeadWebView(view);
        WebView replacement = new WebView(this);
        replacement.setId(R.id.portal_webview);
        replacement.setBackgroundColor(STABLE_BACKGROUND);
        portalWebView = replacement;
        webContainer.addView(replacement, Math.max(0, index),
                oldParams != null ? oldParams
                        : new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT));
        configureWebView(replacement, true);
        // The replacement has committed nothing yet: its first
        // load gets the loading overlay again.
        portalPageCommittedVisible = false;
        // The dead view's desktop proof does not transfer.
        resetDesktopVerification();
        if (desktopLayoutForced) {
            // Same forced 1080 canvas as before the crash, applied
            // before load: no mobile->resize flash on recovery.
            forceDesktopLayoutWidth(replacement);
        }
        downloadBridgeCapability = null;
        portalBridgePageUrl = null;
        mainFrameLoadingUrl = null;
        portalDocumentGeneration++;
        replacement.setVisibility(View.VISIBLE);
        if (recreate && isNetworkAvailable()) {
            offlinePanel.setVisibility(View.GONE);
            loadingOverlay.setBackgroundColor(STABLE_BACKGROUND);
            loadingOverlay.setVisibility(View.VISIBLE);
            replacement.loadUrl(restoreUrl);
        } else if (recreate) {
            showOfflineError(PortalFallbackPolicy.unreachableMessage(
                    false, isEnrolledReady()));
        } else {
            showOfflineError("The portal display restarted "
                    + "repeatedly and was paused to stop it "
                    + "flashing. Tap Retry to load it again; your "
                    + "saved offline changes were not erased.");
        }
        return true;
    }

    /** Destroy a WebView whose renderer is gone: no renderer calls. */
    private void destroyDeadWebView(WebView view) {
        removeDesktopDocumentStartScript(view);
        desktopRefitWidthDp.remove(view);
        try {
            view.removeJavascriptInterface("MukuyuDownloads");
        } catch (Exception ignored) {
            // Bridge may already be gone with the renderer.
        }
        view.setWebChromeClient(null);
        view.setWebViewClient(null);
        ViewGroup parent = (ViewGroup) view.getParent();
        if (parent != null) parent.removeView(view);
        view.destroy();
    }

    private boolean isTrustedUrl(String value) {
        return PortalOriginPolicy.isTrustedPortalUrl(value);
    }

    /** JavaScript-interface callbacks run off the UI thread; consult navigation state cached by WebViewClient. */
    private boolean isTrustedPortalBridgePage() {
        return portalWebView != null && !isFinishing() && !isDestroyed() && isTrustedUrl(portalBridgePageUrl);
    }

    private boolean isValidDownloadBridgeCall(String capability) {
        String expected = downloadBridgeCapability;
        return isTrustedPortalBridgePage() && expected != null && expected.equals(capability);
    }

    private void scheduleInlineBlobFetchTimeout(String requestId) {
        updateHandler.postDelayed(() -> {
            boolean expired = false;
            synchronized (blobTransferLock) {
                if (requestId != null && requestId.equals(inlineBlobFetchId)) {
                    inlineBlobFetchId = null;
                    expired = true;
                }
            }
            if (expired && !isFinishing() && !isDestroyed()) {
                Toast.makeText(MainActivity.this, "The generated download took too long to prepare. Please try again.", Toast.LENGTH_LONG).show();
            }
        }, 60_000L);
    }

    /** Must be called with blobTransferLock held. Rechecks after inactivity, not elapsed file size. */
    private void scheduleBlobTransferTimeoutLocked(String transferId) {
        if (activeBlobTransferTimeout != null) updateHandler.removeCallbacks(activeBlobTransferTimeout);
        activeBlobTransferTimeout = new Runnable() {
            @Override public void run() {
                boolean expired = false;
                long remaining = 0;
                synchronized (blobTransferLock) {
                    if (!isActiveBlobTransfer(transferId)) return;
                    long idle = System.currentTimeMillis() - activeBlobWrittenAt;
                    if (idle >= 60_000L) {
                        clearActiveBlobTransferLocked(true);
                        expired = true;
                    } else {
                        remaining = 60_000L - idle;
                        updateHandler.postDelayed(this, Math.max(1L, remaining));
                    }
                }
                if (expired && !isFinishing() && !isDestroyed()) {
                    Toast.makeText(MainActivity.this, "The generated file stopped transferring. Please try again.", Toast.LENGTH_LONG).show();
                }
            }
        };
        updateHandler.postDelayed(activeBlobTransferTimeout, 60_000L);
    }

    private void handleGeneratedUrlNavigation(WebView source, String url) {
        boolean fromPopup = source == popupWebView;
        String sourceUrl = source == null ? null : source.getUrl();
        if (url.startsWith("blob:")) {
            String origin = url.substring("blob:".length());
            if (!isTrustedUrl(origin)) {
                showUnsupportedDownload();
                return;
            }
            if (fromPopup) closeLoginPopup();
            // The blob registry is origin-scoped; the main page hook
            // fetches and streams it through the download bridge.
            queueBlobDownload(url, guessGeneratedFilename(url, null, null), null);
        } else if (url.startsWith("data:")) {
            if (!isTrustedUrl(sourceUrl) && !isTrustedUrl(portalWebView == null ? null : portalWebView.getUrl())) {
                showUnsupportedDownload();
                return;
            }
            if (fromPopup) closeLoginPopup();
            saveDataUrlDownload(url, guessDataUrlFilename(url, null), null);
        }
    }

    /** intent:// links (e.g. WhatsApp share) with component stripped. */
    private void openIntentUri(String url) {
        try {
            Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            intent.setComponent(null);
            intent.setSelector(null);
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (Exception exception) {
            String fallback = null;
            try {
                fallback = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    .getStringExtra("browser_fallback_url");
            } catch (Exception ignored) { }
            if (fallback != null && fallback.startsWith("https://")) {
                openExternal(Uri.parse(fallback));
            } else {
                Toast.makeText(this, "No app can open that link.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean isDesktopMode() {
        return true;
    }

    private void applyUserAgent(WebSettings settings) {
        if (isDesktopMode()) {
            settings.setUserAgentString(DESKTOP_USER_AGENT);
            applyDesktopUserAgentMetadata(settings);
        } else {
            String fallback = WebSettings.getDefaultUserAgent(this);
            settings.setUserAgentString(fallback + " MukuyuAndroidNative/1");
        }
    }

    /**
     * Align UA Client Hints with the desktop UA string. Without this,
     * Chromium still reports Sec-CH-UA-Mobile: ?1 / platform Android /
     * the phone model from its handset metadata even though the UA
     * string says Linux desktop, and anything keying responsive
     * behaviour off Client Hints (server, CDN, or
     * navigator.userAgentData in the portal) sees a mobile client.
     * Feature-gated: older WebViews without USER_AGENT_METADATA keep
     * the UA-string-only behaviour instead of crashing.
     */
    private void applyDesktopUserAgentMetadata(WebSettings settings) {
        if (!WebViewFeature.isFeatureSupported(
                WebViewFeature.USER_AGENT_METADATA)) {
            return;
        }
        try {
            UserAgentMetadata metadata = new UserAgentMetadata.Builder()
                    .setMobile(PortalDesktopPolicy.DESKTOP_UA_MOBILE)
                    .setPlatform(PortalDesktopPolicy.DESKTOP_UA_PLATFORM)
                    .setPlatformVersion(
                            PortalDesktopPolicy.DESKTOP_UA_PLATFORM_VERSION)
                    .setArchitecture(
                            PortalDesktopPolicy.DESKTOP_UA_ARCHITECTURE)
                    .setBitness(PortalDesktopPolicy.DESKTOP_UA_BITNESS)
                    .setModel(PortalDesktopPolicy.DESKTOP_UA_MODEL)
                    .setFullVersion(
                            PortalDesktopPolicy.DESKTOP_UA_FULL_VERSION)
                    .setBrandVersionList(java.util.Collections.singletonList(
                            new UserAgentMetadata.BrandVersion.Builder()
                                    .setBrand(
                                            PortalDesktopPolicy.DESKTOP_UA_BRAND)
                                    .setMajorVersion(PortalDesktopPolicy
                                            .DESKTOP_UA_MAJOR_VERSION)
                                    .setFullVersion(PortalDesktopPolicy
                                            .DESKTOP_UA_FULL_VERSION)
                                    .build()))
                    .build();
            WebSettingsCompat.setUserAgentMetadata(settings, metadata);
        } catch (RuntimeException ignored) {
            // Metadata is a hint alignment, never a startup blocker:
            // a WebView that rejects it still gets the desktop UA
            // string and viewport pinning.
        }
    }

    private void hideCustomView() {
        if (customView == null) return;
        webContainer.removeView(customView);
        if (portalWebView != null && (offlinePanel == null
                || offlinePanel.getVisibility() != View.VISIBLE)) {
            portalWebView.setVisibility(View.VISIBLE);
        }
        customView = null;
        if (customViewCallback != null) customViewCallback.onCustomViewHidden();
        customViewCallback = null;
        if (fullscreen) setFullscreen(false);
    }

    /** Long-press a link/image: open, download, or copy instead of nothing. */
    private boolean showLinkContextMenu(WebView view) {
        WebView.HitTestResult result = view.getHitTestResult();
        if (result == null) return false;
        int type = result.getType();
        final String extra = result.getExtra();
        boolean isImage = type == WebView.HitTestResult.IMAGE_TYPE
            || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        boolean isLink = type == WebView.HitTestResult.SRC_ANCHOR_TYPE
            || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        if (extra == null || (!isImage && !isLink)) return false;
        final String[] actions = isImage
            ? new String[]{"Download image", "Open image", "Copy link"}
            : new String[]{"Open link", "Download link", "Copy link"};
        new AlertDialog.Builder(this)
            .setTitle(extra.length() > 120 ? extra.substring(0, 120) + "…" : extra)
            .setItems(actions, (dialog, which) -> {
                if (which == 2) {
                    android.content.ClipboardManager clipboard =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText("Mukuyu link", extra));
                        Toast.makeText(this, "Link copied.", Toast.LENGTH_SHORT).show();
                    }
                } else if (which == 0 && isImage || which == 1 && !isImage) {
                    DownloadUrlPolicy.Kind kind = DownloadUrlPolicy.classify(extra);
                    if (kind == DownloadUrlPolicy.Kind.HTTPS) {
                        enqueueDownload(extra, view.getSettings().getUserAgentString(), null, null);
                    } else if (kind == DownloadUrlPolicy.Kind.BLOB || kind == DownloadUrlPolicy.Kind.DATA) {
                        handleGeneratedUrlNavigation(view, extra);
                    } else {
                        Toast.makeText(this, "That link cannot be downloaded.", Toast.LENGTH_LONG).show();
                    }
                } else if (isTrustedUrl(extra)) {
                    view.loadUrl(extra);
                } else if (extra.startsWith("https://")) {
                    openExternal(Uri.parse(extra));
                }
            })
            .show();
        return true;
    }

    private void openExternal(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            startActivity(intent);
        } catch (Exception exception) {
            Toast.makeText(this, "No app can open that link.", Toast.LENGTH_LONG).show();
        }
    }

    private DownloadListener createDownloadListener(WebView sourceView) {
        return (url, userAgent, contentDisposition, mimeType, contentLength) -> {
            DownloadUrlPolicy.Kind kind = DownloadUrlPolicy.classify(url);
            if (kind == DownloadUrlPolicy.Kind.HTTPS) {
                enqueueDownload(url, userAgent, contentDisposition, mimeType);
            } else if (kind == DownloadUrlPolicy.Kind.BLOB) {
                String source = url.substring("blob:".length());
                if (!isTrustedUrl(source)) {
                    showUnsupportedDownload();
                    return;
                }
                if (sourceView == popupWebView) closeLoginPopup();
                queueBlobDownload(url, guessGeneratedFilename(url, contentDisposition, mimeType), mimeType);
            } else if (kind == DownloadUrlPolicy.Kind.DATA) {
                String pageUrl = sourceView == null ? null : sourceView.getUrl();
                if (!isTrustedUrl(pageUrl)) {
                    showUnsupportedDownload();
                    return;
                }
                if (sourceView == popupWebView) closeLoginPopup();
                saveDataUrlDownload(url, guessDataUrlFilename(url, mimeType), mimeType);
            } else {
                showUnsupportedDownload();
            }
        };
    }

    private void showUnsupportedDownload() {
        Toast.makeText(this, "Only secure HTTPS links and files generated in the school portal can be downloaded.", Toast.LENGTH_LONG).show();
    }

    private void queueBlobDownload(String url, String fileName, String mimeType) {
        String requestId = UUID.randomUUID().toString();
        synchronized (blobTransferLock) {
            if (activeBlobTransferId != null || pendingBlobFile != null || pendingInlineBlobUrl != null || inlineBlobFetchId != null || dataDownloadPreparing) {
                Toast.makeText(this, "Finish the current file save before starting another download.", Toast.LENGTH_LONG).show();
                return;
            }
            pendingInlineBlobId = requestId;
            pendingInlineBlobUrl = url;
        }
        String script = "window.__mukuyuSaveDownloadUrl&&window.__mukuyuSaveDownloadUrl("
            + JSONObject.quote(requestId) + "," + JSONObject.quote(fileName) + "," + JSONObject.quote(normalizeMimeType(mimeType)) + ");";
        portalWebView.evaluateJavascript(script, null);
        updateHandler.postDelayed(() -> {
            boolean expired = false;
            synchronized (blobTransferLock) {
                if (requestId.equals(pendingInlineBlobId)) {
                    pendingInlineBlobId = null;
                    pendingInlineBlobUrl = null;
                    expired = true;
                }
            }
            if (expired && !isFinishing() && !isDestroyed()) {
                Toast.makeText(MainActivity.this, "The generated download could not be prepared. Please try again.", Toast.LENGTH_LONG).show();
            }
        }, 15_000L);
    }

    private String guessGeneratedFilename(String url, String contentDisposition, String mimeType) {
        String guessed = null;
        try {
            guessed = URLUtil.guessFileName(url, contentDisposition, mimeType);
        } catch (Exception ignored) { }
        if (guessed == null || guessed.trim().isEmpty()
                || guessed.equalsIgnoreCase("download")
                || guessed.equalsIgnoreCase("downloadfile.bin")) {
            guessed = "Mukuyu-download";
        }
        String safe = DownloadFilePolicy.ensureExtension(guessed, mimeType);
        if (DownloadFilePolicy.extensionOf(safe) == null) {
            String extension = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(normalizeMimeType(mimeType));
            if (extension != null && !extension.trim().isEmpty()) safe += "." + extension;
        }
        return safe;
    }

    private String guessDataUrlFilename(String url, String mimeType) {
        String candidateMime = mimeType;
        if (candidateMime == null || candidateMime.trim().isEmpty()) {
            int comma = url == null ? -1 : url.indexOf(',');
            if (comma >= 5 && comma <= 5 + 1024) candidateMime = url.substring(5, comma).split(";", 2)[0];
        }
        String extension = DownloadFilePolicy.extensionForMime(candidateMime);
        if (extension == null) {
            extension = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(normalizeMimeType(candidateMime));
        }
        return sanitizeFilename("Mukuyu-download" + (extension == null || extension.trim().isEmpty() ? "" : "." + extension));
    }

    private String normalizeMimeType(String raw) {
        return DownloadFilePolicy.normalizeMimeType(raw);
    }

    private String normalizeMimeType(String raw, String fileName) {
        return DownloadFilePolicy.normalizeMimeType(raw, fileName);
    }

    private void saveDataUrlDownload(String url, String fileName, String reportedMimeType) {
        int comma = url.indexOf(',');
        int fragment = url.indexOf('#');
        if (comma < 5 || comma > 5 + 1024 || (fragment >= 0 && fragment < comma)) {
            Toast.makeText(this, "The generated file could not be prepared.", Toast.LENGTH_LONG).show();
            return;
        }
        String metadata = url.substring(5, comma);
        boolean base64 = metadata.toLowerCase(Locale.ROOT).endsWith(";base64");
        String declaredMime = metadata.split(";", 2)[0];
        String mime = normalizeMimeType(reportedMimeType == null || reportedMimeType.trim().isEmpty() ? declaredMime : reportedMimeType);
        int payloadStart = comma + 1;
        int payloadEnd = fragment >= 0 ? fragment : url.length();
        int encodedChars = payloadEnd - payloadStart;
        if (encodedChars > MAX_DATA_URL_ENCODED_CHARS) {
            Toast.makeText(this, "This generated data URL exceeds the safe mobile size limit. Try the portal's standard download or export a smaller file.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            DataUrlPayloadInputStream.enforceEncodedLength(encodedChars, base64, MAX_GENERATED_FILE_BYTES);
        } catch (IOException tooLarge) {
            Toast.makeText(this, "This generated file is too large to prepare safely on this phone.", Toast.LENGTH_LONG).show();
            return;
        }
        synchronized (blobTransferLock) {
            if (activeBlobTransferId != null || pendingBlobFile != null || pendingInlineBlobUrl != null || inlineBlobFetchId != null || dataDownloadPreparing) {
                Toast.makeText(this, "Finish the current file save before starting another download.", Toast.LENGTH_LONG).show();
                return;
            }
            dataDownloadPreparing = true;
            dataDownloadGeneration = portalDocumentGeneration;
        }
        final long documentGeneration = dataDownloadGeneration;
        try {
            downloadExecutor.execute(() -> {
            File file = null;
            try {
                InputStream input = new DataUrlPayloadInputStream(url, payloadStart, payloadEnd);
                if (base64) input = new Base64InputStream(input, Base64.DEFAULT);
                file = writeGeneratedFile(input);
                File savedFile = file;
                runOnUiThread(() -> {
                    boolean current;
                    synchronized (blobTransferLock) {
                        current = dataDownloadPreparing && dataDownloadGeneration == documentGeneration
                            && portalDocumentGeneration == documentGeneration;
                    }
                    if (!current || isFinishing() || isDestroyed()) {
                        savedFile.delete();
                        return;
                    }
                    startGeneratedFileSave(savedFile, fileName, mime, true);
                });
            } catch (Exception exception) {
                if (file != null) file.delete();
                synchronized (blobTransferLock) {
                    if (dataDownloadGeneration == documentGeneration) dataDownloadPreparing = false;
                }
                runOnUiThread(() -> {
                    if (portalDocumentGeneration == documentGeneration && !isFinishing() && !isDestroyed()) {
                        Toast.makeText(MainActivity.this,
                            "The generated file could not be prepared. Check available storage and try again.", Toast.LENGTH_LONG).show();
                    }
                });
            }
            });
        } catch (RuntimeException rejected) {
            synchronized (blobTransferLock) {
                if (dataDownloadGeneration == documentGeneration) dataDownloadPreparing = false;
            }
            if (portalDocumentGeneration == documentGeneration && !isFinishing() && !isDestroyed()) {
                Toast.makeText(this, "The generated file could not be prepared. Please retry.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private File writeGeneratedFile(InputStream source) throws IOException {
        File file = File.createTempFile("mukuyu-generated-", ".tmp", getCacheDir());
        long total = 0;
        try (InputStream input = source; OutputStream output = new FileOutputStream(file)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_GENERATED_FILE_BYTES) throw new IOException("Generated file exceeds the safe size limit.");
                output.write(buffer, 0, read);
            }
        } catch (Exception exception) {
            file.delete();
            throw exception;
        }
        return file;
    }

    private void startGeneratedFileSave(File file, String fileName, String mimeType) {
        startGeneratedFileSave(file, fileName, mimeType, false);
    }

    private void startGeneratedFileSave(File file, String fileName, String mimeType, boolean completingDataUrl) {
        if (file == null || !file.exists()) {
            if (completingDataUrl) synchronized (blobTransferLock) { dataDownloadPreparing = false; }
            Toast.makeText(this, "The generated file could not be prepared.", Toast.LENGTH_LONG).show();
            return;
        }
        if (isFinishing() || isDestroyed()) {
            if (completingDataUrl) synchronized (blobTransferLock) { dataDownloadPreparing = false; }
            file.delete();
            return;
        }
        synchronized (blobTransferLock) {
            if (pendingBlobFile != null || inlineBlobFetchId != null || (activeBlobTransferId != null && !file.equals(activeBlobFile))
                || (!completingDataUrl && dataDownloadPreparing)) {
                if (completingDataUrl) dataDownloadPreparing = false;
                file.delete();
                Toast.makeText(this, "Finish the current file save before starting another download.", Toast.LENGTH_LONG).show();
                return;
            }
            if (completingDataUrl) dataDownloadPreparing = false;
            pendingBlobFile = file;
            pendingBlobName = DownloadFilePolicy.ensureExtension(fileName, mimeType);
            pendingBlobMime = normalizeMimeType(mimeType, pendingBlobName);
            if (file.equals(activeBlobFile)) clearActiveBlobTransferLocked(false);
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(pendingBlobMime);
        intent.putExtra(Intent.EXTRA_TITLE, pendingBlobName);
        try {
            startActivityForResult(intent, REQUEST_SAVE_FILE);
        } catch (Exception exception) {
            clearPendingGeneratedFile(true);
            Toast.makeText(this, "No file picker is available on this device.", Toast.LENGTH_LONG).show();
        }
    }

    private void clearPendingGeneratedFile(boolean deleteFile) {
        File file;
        synchronized (blobTransferLock) {
            file = pendingBlobFile;
            pendingBlobFile = null;
            pendingBlobMime = null;
            pendingBlobName = null;
        }
        if (deleteFile && file != null) file.delete();
    }

    private boolean isActiveBlobTransfer(String transferId) {
        return transferId != null && transferId.equals(activeBlobTransferId);
    }

    /** Must be called with blobTransferLock held. */
    private void clearActiveBlobTransferLocked(boolean deleteFile) {
        if (activeBlobTransferTimeout != null) updateHandler.removeCallbacks(activeBlobTransferTimeout);
        activeBlobTransferTimeout = null;
        try { if (activeBlobOutput != null) activeBlobOutput.close(); } catch (Exception ignored) { }
        File file = activeBlobFile;
        activeBlobFile = null;
        activeBlobOutput = null;
        activeBlobTransferId = null;
        activeBlobName = null;
        activeBlobMime = null;
        activeBlobExpectedBytes = 0;
        activeBlobWrittenBytes = 0;
        activeBlobWrittenAt = 0;
        if (deleteFile && file != null) file.delete();
    }

    private void enqueueDownload(String url, String userAgent, String contentDisposition, String mimeType) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
            && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingDownloadUrl = url;
            pendingDownloadUserAgent = userAgent;
            pendingDownloadDisposition = contentDisposition;
            pendingDownloadMimeType = mimeType;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE_PERMISSION);
            return;
        }
        enqueueDownloadWithPermission(url, userAgent, contentDisposition, mimeType);
    }

    private void enqueueDownloadWithPermission(String url, String userAgent, String contentDisposition, String mimeType) {
        try {
            String fileName = guessGeneratedFilename(url, contentDisposition, mimeType);
            String effectiveMime = normalizeMimeType(mimeType, fileName);
            // Keep the exact linked-document name from the real website.
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setTitle(fileName);
            request.setDescription("Downloading from Mukuyu Junior School");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(false);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Mukuyu/" + fileName);
            request.setMimeType(effectiveMime);
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) request.addRequestHeader("Cookie", cookie);
            if (userAgent != null && !userAgent.isEmpty()) request.addRequestHeader("User-Agent", userAgent);
            String referer = PortalOriginPolicy.refererOriginFor(
                portalWebView == null ? null : portalWebView.getUrl());
            if (referer != null) request.addRequestHeader("Referer", referer);
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            long id = manager.enqueue(request);
            lastDownloadId = id;
            lastDownloadName = fileName;
            lastDownloadMime = effectiveMime;
            Toast.makeText(this, "Download started. It will appear in Downloads / Mukuyu Junior School.", Toast.LENGTH_LONG).show();
        } catch (Exception exception) {
            Toast.makeText(this, "The download could not be started. Please retry.", Toast.LENGTH_LONG).show();
        }
    }

    private String uniqueDownloadFilename(String fileName) {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        return DownloadFilePolicy.uniqueFilename(fileName, stamp);
    }

    private void openIanTechAi() { String[] options = {"Request a document", "Detect errors and auto-fix", "Open Ian Tech AI chat"}; new AlertDialog.Builder(this).setTitle("Ian Tech AI chat").setItems(options, (dialog, which) -> { String prompt = which == 0 ? "Tell Ian Tech AI which document you need from the Mukuyu portal." : which == 1 ? "Tell Ian Tech AI the error you saw; it can detect the cause and auto-fix the linked website and app." : "Chat with Ian Tech AI about the Mukuyu portal."; Toast.makeText(this, prompt, Toast.LENGTH_LONG).show(); openExternal(Uri.parse("https://muse.ai")); }).setNegativeButton("Cancel", null).show(); } private void openDownloads() {
        } private void openDownloads() { startActivity(new Intent(this, DownloadsActivity.class));
    }

    private void setupDownloadReceiver() {
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id == lastDownloadId) {
                    lastDownloadId = -1L;
                    if (!isDownloadSuccessful(id)) {
                        Toast.makeText(MainActivity.this, "The download failed. Check your connection or available storage, then try again.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    openDownloadedDocument(id,
                        DownloadFilePolicy.isPdf(lastDownloadName, lastDownloadMime));
                }
            }
        };
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(downloadReceiver, filter);
    }

    private void openDownloadedDocument(long id, boolean openAsPdf) {
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        // DownloadManager may return file:// (legacy Downloads
        // path); re-issue as content:// or opening/sharing throws
        // FileUriExposedException on API 24+.
        Uri uri = com.mukuyujuniorschool.portal.reports.ReportFileActions
                .contentUriForDownload(
                        this, manager.getUriForDownloadedFile(id));
        if (uri == null) {
            Toast.makeText(this, "The document was downloaded but could not be opened.", Toast.LENGTH_LONG).show();
            return;
        }
        String mime = normalizeMimeType(manager.getMimeTypeForDownloadedFile(id), lastDownloadName);
        if (openAsPdf || DownloadFilePolicy.isPdf(lastDownloadName, mime)) {
            openPdfViewer(uri);
        } else {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(Intent.createChooser(intent, "Open document with"));
            } catch (Exception exception) {
                Toast.makeText(this, "The file is saved in Downloads. Install a compatible document viewer to open it.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean isDownloadSuccessful(long id) {
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (manager == null) return false;
        Cursor cursor = null;
        try {
            cursor = manager.query(new DownloadManager.Query().setFilterById(id));
            if (cursor == null || !cursor.moveToFirst()) return false;
            int statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            return statusIndex >= 0 && cursor.getInt(statusIndex) == DownloadManager.STATUS_SUCCESSFUL;
        } catch (Exception exception) {
            return false;
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    private void openPdfViewer(Uri uri) {
        Intent intent = new Intent(this, PdfViewerActivity.class);
        intent.setDataAndType(uri, "application/pdf");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(intent);
    }

    /** Adds the Download / update app tab under the online
     *  dashboard drawer tabs (after Settings). */
    private void injectUpdatesDrawerTab(WebView view) {
        String capability = downloadBridgeCapability;
        if (view != portalWebView || capability == null
                || !isTrustedUrl(view.getUrl())) return;
        view.evaluateJavascript(PortalDesktopPolicy
                .updatesDrawerTabScript(JSONObject.quote(capability)), null);
    }

    private void injectBlobDownloadHook(WebView view) {
        String capability = downloadBridgeCapability;
        if (view != portalWebView || capability == null || !isTrustedUrl(view.getUrl())) return;
        String script = "(function(){"
            + "if(window.__mukuyuBlobHook)return;window.__mukuyuBlobHook=true;var capability=" + JSONObject.quote(capability) + ";"
            + "var nativeBridge=window.MukuyuDownloads;"
            + "if(nativeBridge){var facade={};var methods=['cacheWorkspaceSnapshot','saveOfflineSyncToken','hasOfflineSyncToken','getOfflineEnrollmentFailureMessage','cacheAuthorizedModule','getAuthorizedModule','beginBlobSave','appendBlobChunk','finishBlobSave','cancelBlobSave','reserveInlineBlobFetch','takePendingBlobUrl','showDownloadMessage'];"
            + "for(var i=0;i<methods.length;i++){(function(k){if(typeof nativeBridge[k]==='function')facade[k]=function(){return nativeBridge[k].apply(nativeBridge,arguments)}})(methods[i])}"
            + "facade.showMessage=function(message){return nativeBridge.showMessage(capability,message)};"
            + "facade.getInstallationId=function(){return nativeBridge.getInstallationId(capability)};"
            + "facade.openUpdates=function(){return nativeBridge.openUpdates(capability)};"
            + "facade.saveBase64=function(name,mime,encoded){if(typeof encoded!=='string'||encoded.length>" + MAX_DATA_URL_ENCODED_CHARS + "){facade.showMessage('The generated file exceeds the safe mobile size limit.');return false}"
            + "var type=mime||'application/octet-stream',url='data:'+type+';base64,'+encoded,reservation=nativeBridge.reserveInlineBlobFetch(capability,url);"
            + "if(!reservation){facade.showMessage('The generated file could not be prepared for saving.');return false}fetchGenerated(url,name||'Mukuyu-download',type,reservation);return true};"
            + "try{Object.defineProperty(window,'MukuyuDownloads',{value:facade,writable:false,configurable:true})}catch(e){window.MukuyuDownloads=facade}}"
            + "var activeUrls=Object.create(null);function fetchGenerated(url,name,mime,reservation){if(activeUrls[url]){fail(reservation,'This generated file is already being prepared.');return}activeUrls[url]=true;"
            + "fetch(url).then(function(r){if(!r.ok)throw Error('download failed');return r.blob()}).then(function(x){if(!x.type&&mime)x=new Blob([x],{type:mime});saveBlob(name,x,reservation)})"
            + ".catch(function(){fail(reservation,'The generated file could not be prepared for download.')}).then(function(){delete activeUrls[url]})}"
            + "function fail(id,text){var b=window.MukuyuDownloads;if(b){if(id)b.cancelBlobSave(capability,id);b.showDownloadMessage(capability,text||'The generated file could not be prepared')}}"
            + "function saveBlob(name,blob,reservation){var b=window.MukuyuDownloads;if(!b||!b.beginBlobSave){fail(reservation,'Android file saving is unavailable.');return}"
            + "var id=b.beginBlobSave(capability,reservation,name||'Mukuyu-download',blob.type||'application/octet-stream',blob.size);"
            + "if(!id){fail(reservation,'The file could not be prepared for saving. Check storage and try again.');return}"
            + "var pos=0,chunkSize=262144;function next(){if(pos>=blob.size){if(!b.finishBlobSave(capability,id))fail(id,'The file could not be completed.');return}"
            + "var end=Math.min(pos+chunkSize,blob.size),reader=new FileReader();reader.onerror=function(){fail(id,'The generated file could not be read.');};"
            + "reader.onload=function(){try{var bytes=new Uint8Array(reader.result),binary='';for(var i=0;i<bytes.length;i++)binary+=String.fromCharCode(bytes[i]);"
            + "if(!b.appendBlobChunk(capability,id,btoa(binary))){fail(id,'The generated file could not be saved. Check available storage.');return}pos=end;next()}catch(e){fail(id,'The generated file could not be saved.')}};"
            + "reader.readAsArrayBuffer(blob.slice(pos,end))}next()}"
            + "window.__mukuyuSaveDownloadUrl=function(id,name,mime){var b=window.MukuyuDownloads;if(!b)return;var url=b.takePendingBlobUrl(capability,id);"
            + "if(!url){fail(id,'The generated file link expired. Please prepare it again.');return}"
            + "fetchGenerated(url,name,mime,id)};"
            + "document.addEventListener('click',function(e){var a=e.target&&e.target.closest?e.target.closest('a[download]'):null;"
            + "if(!a||!a.href||(!a.href.startsWith('blob:')&&!a.href.startsWith('data:'))||!window.MukuyuDownloads)return;"
            + "e.preventDefault();var name=a.getAttribute('download')||'Mukuyu-download';"
            + "if(a.href.startsWith('data:')&&a.href.length>" + MAX_DATA_URL_ENCODED_CHARS + "){fail(null,'This generated data URL exceeds the safe mobile size limit. Try the portal\\'s standard download or export a smaller file.');return}"
            + "var reservation=window.MukuyuDownloads.reserveInlineBlobFetch(capability,a.href);if(!reservation){fail(null,'Finish the current file save before starting another download.');return}"
            + "fetchGenerated(a.href,name,'',reservation)},true)})();";
        view.evaluateJavascript(script, null);
    }

    private void injectWorkspaceCacheBridge(WebView view) {
        if (view != portalWebView || !isTrustedUrl(view.getUrl())) return;
        long documentGeneration = portalDocumentGeneration;
        if (workspaceCacheNonce != null
            && workspaceCacheNonceDocumentGeneration == documentGeneration) return;
        workspaceCacheNonce = UUID.randomUUID().toString();
        workspaceCacheNonceDocumentGeneration = documentGeneration;
        workspaceCacheNonceGeneration = OfflineCacheStore.currentAuthorizedWorkspaceGeneration();
        String nonce = JSONObject.quote(workspaceCacheNonce);
        view.evaluateJavascript("window.__MUKUYU_WORKSPACE_CACHE_NONCE=" + nonce
            + ";window.dispatchEvent(new Event('mukuyu-workspace-cache-ready'));", null);
    }

    /**
     * (Re)apply the desktop fit scale. setInitialScale is consumed
     * by page loads, so re-applying before each trusted navigation
     * (routeNavigation) and on width change keeps a pinch-zoom or
     * a served initial-scale=1 from carrying a phone-width visual
     * viewport into the next page. Layout width itself comes from
     * the rewritten viewport meta (width=1080).
     */
    private void applyDesktopInitialScale(WebView view) {
        if (view == null) return;
        // Meta is the ONE scale authority (width=1080,
        // initial-scale=containerDp/1080). A setInitialScale
        // percent stacked on it double-scaled/conflicted and
        // left a phone-width visual viewport (mobile column +
        // 100dvh cream blank). 0 clears any earlier percent.
        view.setInitialScale(
                PortalDesktopPolicy.desktopInitialScalePercent());
    }

    /**
     * Width for viewport-meta / initial-scale purposes. Forced
     * layout: the 1080 canvas (scale 1 in the meta; the View
     * transform alone fits it to the container). Otherwise the
     * view/container width, whose fit scale the meta pins.
     */
    private int viewportWidthDp(WebView view) {
        boolean forced = desktopLayoutForced && view == portalWebView;
        return PortalDesktopPolicy.viewportWidthDpFor(
                forced, currentWidthDp(view));
    }

    /** Viewport pin script: forced layout pins the canvas width
     *  itself at scale 1 (View transform fits it); otherwise the
     *  container fit scale. */
    private String desktopViewportScript(WebView view) {
        return PortalDesktopPolicy.viewportScript(
                viewportWidthDp(view));
    }

    private int currentWidthDp(View view) {
        float density = getResources().getDisplayMetrics().density;
        int widthPx = view != null && view.getWidth() > 0
                ? view.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        return density > 0 ? Math.round(widthPx / density) : widthPx;
    }

    /**
     * Document-start script (before page scripts/layout) pinning the
     * desktop viewport on trusted portal origins only. Fallback is
     * the HTML intercept + late injection below.
     */
    /**
     * The portal service worker can serve cached navigation HTML
     * (device-width viewport) without WebViewClient intercept ever
     * firing, leaving the mobile layout. Route SW requests through
     * the same desktop rewrite; non-document requests return null
     * and the service worker proceeds normally. SW navigation
     * fetches are classified by path/fetch metadata, not
     * isForMainFrame (unreliable for SW-made requests).
     */
    private void installServiceWorkerDesktopIntercept() {
        if (serviceWorkerClientInstalled) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        serviceWorkerClientInstalled = true;
        try {
            ServiceWorkerController.getInstance()
                    .setServiceWorkerClient(new ServiceWorkerClient() {
                        @Override
                        public WebResourceResponse shouldInterceptRequest(
                                WebResourceRequest request) {
                            return interceptDesktopHtml(portalWebView, request, true);
                        }
                    });
        } catch (Exception ignored) {
            // Document-start + WebViewClient intercept still apply.
        }
    }

    private void installDesktopDocumentStartScript(WebView view) {
        try {
            if (!WebViewFeature.isFeatureSupported(
                    WebViewFeature.DOCUMENT_START_SCRIPT)) return;
            java.util.Set<String> origins = new HashSet<>();
            origins.add("https://" + PortalOriginPolicy.PRIMARY_HOST);
            origins.add("https://" + PortalOriginPolicy.ALTERNATE_HOST);
            // Replace, never stack: the script bakes in the width, so
            // after rotation the old handler would pin the stale
            // portrait initial-scale on the next navigation.
            removeDesktopDocumentStartScript(view);
            ScriptHandler handler =
                    WebViewCompat.addDocumentStartJavaScript(view,
                            desktopViewportScript(view),
                            origins);
            desktopScriptHandlers.put(view, handler);
        } catch (Exception ignored) {
            // Intercept + injection still apply.
        }
    }

    private void removeDesktopDocumentStartScript(WebView view) {
        ScriptHandler handler = desktopScriptHandlers.remove(view);
        if (handler != null) {
            try {
                handler.remove();
            } catch (Exception ignored) {
                // WebView already gone; nothing to unregister.
            }
        }
    }

    /**
     * Post a desktop refit for after the pending layout pass, when
     * the view width is the new (post-rotation) width. Coalesced by
     * width: repeated layout/config callbacks for the same final
     * width refit once. The refit updates the initial scale, the
     * document-start script width for future navigations, and the
     * live page's pinned viewport content.
     */
    private void postDesktopRefit(WebView view) {
        if (view == null) return;
        view.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (view != portalWebView && view != popupWebView) return;
            if (desktopLayoutForced && view == portalWebView) {
                // Forced canvas width (1080px) is not a rotation:
                // refitting from it re-pinned viewport at scale 1 and
                // looped resize/reflow = screen flashing + ANR.
                applyForcedDesktopGeometry(view);
                return;
            }
            int widthDp = currentWidthDp(view);
            Integer last = desktopRefitWidthDp.get(view);
            if (last != null && last == widthDp) return;
            desktopRefitWidthDp.put(view, widthDp);
            try {
                applyDesktopInitialScale(view);
            } catch (RuntimeException ignored) {
                return; // destroyed between post and run
            }
            installDesktopDocumentStartScript(view);
            if (isTrustedUrl(view.getUrl())) {
                applyResponsiveViewport(view);
            }
        });
    }

    private static String headerValue(Map<String, String> headers,
            String name) {
        if (headers == null) return null;
        String value = headers.get(name);
        if (value != null) return value;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    /**
     * Main-frame trusted-portal HTML: fetch and rewrite the viewport
     * meta before Chromium parses it. JS mutation after load was too
     * late (layout viewport fixed at device-width = mobile portal).
     * Any doubt (non-GET, redirect, non-200, non-HTML, error) returns
     * null and WebView loads normally.
     */
    private WebResourceResponse interceptDesktopHtml(
            WebView view, WebResourceRequest request,
            boolean fromServiceWorker) {
        try {
            if (request == null) return null;
            if (!"GET".equalsIgnoreCase(request.getMethod())) return null;
            String url = request.getUrl() == null
                    ? null : request.getUrl().toString();
            if (!isTrustedUrl(url)) return null;
            Map<String, String> reqHeaders = request.getRequestHeaders();
            String accept = headerValue(reqHeaders, "Accept");
            // Service-worker navigation fetches are not reliably
            // main-frame; classify document requests by path/fetch
            // metadata there (PortalDesktopPolicy), otherwise the
            // served device-width HTML wins and layout stays mobile.
            desktopInterceptInvoked.incrementAndGet();
            if (!PortalDesktopPolicy.isDesktopDocumentRequest(
                    request.getUrl().getPath(), accept,
                    headerValue(reqHeaders, "Sec-Fetch-Mode"),
                    headerValue(reqHeaders, "Sec-Fetch-Dest"),
                    request.isForMainFrame(), fromServiceWorker)) {
                return null;
            }
            HttpURLConnection connection =
                    (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("User-Agent", DESKTOP_USER_AGENT);
            connection.setRequestProperty("Accept-Encoding", "gzip");
            if (accept != null) connection.setRequestProperty("Accept", accept);
            String acceptLanguage =
                    headerValue(reqHeaders, "Accept-Language");
            if (acceptLanguage != null) {
                connection.setRequestProperty(
                        "Accept-Language", acceptLanguage);
            }
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) {
                connection.setRequestProperty("Cookie", cookie);
            }
            int status = connection.getResponseCode();
            // Preserve session cookies on every response, redirects
            // included (sign-in bounce sets them there).
            boolean cookiesSet = false;
            for (Map.Entry<String, List<String>> e
                    : connection.getHeaderFields().entrySet()) {
                if (e.getKey() != null
                        && "set-cookie".equalsIgnoreCase(e.getKey())) {
                    for (String value : e.getValue()) {
                        CookieManager.getInstance().setCookie(url, value);
                        cookiesSet = true;
                    }
                }
            }
            if (cookiesSet) {
                // Intercept thread, not main: make the sign-in
                // session cookie durable/visible before Chromium
                // follows the redirect we hand back, or the next
                // hop can race it and bounce back to login.
                CookieManager.getInstance().flush();
            }
            if (status == 301 || status == 302 || status == 303
                    || status == 307 || status == 308) {
                // Returning null let Chromium follow the redirect
                // to un-rewritten (mobile) HTML. Answer with the
                // redirect itself so the next hop is intercepted
                // and rewritten too.
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) return null;
                String target = new URL(new URL(url), location).toString();
                if (!isTrustedUrl(target)) return null;
                Map<String, String> redirectHeaders = new HashMap<>();
                redirectHeaders.put("Location", target);
                return new WebResourceResponse("text/html", "UTF-8",
                        status, "Redirect", redirectHeaders,
                        new java.io.ByteArrayInputStream(new byte[0]));
            }
            if (status != HttpURLConnection.HTTP_OK) {
                connection.disconnect();
                return null;
            }
            String type = connection.getContentType();
            if (type == null || !type.toLowerCase(Locale.ROOT)
                    .contains("text/html")) {
                connection.disconnect();
                return null;
            }
            // Bail on encodings/charsets we cannot faithfully decode
            // (brotli "br" despite asking for gzip, non-UTF-8
            // charset): rewriting those bytes as UTF-8 would corrupt
            // the page. Returning null lets the WebView refetch and
            // decode natively; the JS viewport pin still applies.
            if (PortalDesktopPolicy.shouldBailDesktopIntercept(
                    connection.getContentEncoding(), type)) {
                connection.disconnect();
                return null;
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            InputStream rawIn = connection.getInputStream();
            String encoding = connection.getContentEncoding();
            try (InputStream in = encoding != null && encoding.toLowerCase(Locale.ROOT).contains("gzip")
                    ? new java.util.zip.GZIPInputStream(rawIn) : rawIn) {
                byte[] chunk = new byte[16384];
                int read;
                while ((read = in.read(chunk)) != -1) {
                    buffer.write(chunk, 0, read);
                    if (buffer.size() > 4 * 1024 * 1024) {
                        connection.disconnect();
                        return null;
                    }
                }
            }
            Map<String, String> headers = new HashMap<>();
            for (Map.Entry<String, List<String>> e
                    : connection.getHeaderFields().entrySet()) {
                if (e.getKey() == null || e.getValue().isEmpty()) continue;
                String key = e.getKey().toLowerCase(Locale.ROOT);
                if (key.equals("content-length")
                        || key.equals("content-encoding")
                        || key.equals("transfer-encoding")
                        // Body is rewritten: the origin ETag no
                        // longer describes these bytes and must not
                        // be cached/revalidated against them.
                        || key.equals("etag")
                        || key.equals("set-cookie")) continue;
                headers.put(e.getKey(), e.getValue().get(0));
            }
            connection.disconnect();
            byte[] body = buffer.toByteArray();
            if (PortalDesktopPolicy.htmlBytesDeclareUnsupportedCharset(
                    body, body.length)) {
                return null;
            }
            String html = new String(body, StandardCharsets.UTF_8);
            desktopInterceptRewritten.incrementAndGet();
            // Forced: served meta describes the canvas itself
            // (widened past 1080 in a wider container), scale 1.
            String rewritten = PortalDesktopPolicy
                    .rewriteHtmlViewport(html,
                            viewportWidthDp(view));
            return new WebResourceResponse("text/html", "UTF-8", status,
                    "OK", headers, new java.io.ByteArrayInputStream(
                            rewritten.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            desktopInterceptBailed.incrementAndGet();
            android.util.Log.i("MukuyuDesktop",
                    "intercept bail: " + exception.getClass()
                            .getSimpleName());
            return null;
        }
    }

    /** A replacement WebView / new configuration has proven
     *  nothing yet: forget the old verification and its throttle. */
    private void resetDesktopVerification() {
        desktopVerifiedThisProcess = false;
        lastDesktopVerifyAt = 0L;
    }

    /** Settings can claim desktop while SW/cache/SPA still lays out
     * mobile. Verify actual innerWidth; one cache-clear reload only,
     * never loop, never during a load/POST navigation. */

    private void verifyDesktopInnerWidth(final WebView view,
            final String url) {
        verifyDesktopInnerWidth(view, url, false);
    }

    private void verifyDesktopInnerWidth(final WebView view,
            final String url, boolean bypassThrottle) {
        if (view == null || desktopVerifiedThisProcess) return;
        // Never consume the throttle for a page that cannot be
        // verified (config change on blank/untrusted): the next
        // trusted pageFinished must still verify immediately.
        if (!isTrustedUrl(url)) return;
        if (isFinishing() || isDestroyed()) return;
        long now = System.currentTimeMillis();
        // Stage-2 escalation re-verifies immediately: it must not
        // be swallowed by the throttle timestamp its own stage-1
        // verification just set.
        if (!bypassThrottle && now - lastDesktopVerifyAt < 10_000L) return;
        lastDesktopVerifyAt = now;
        view.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (view != portalWebView || !isTrustedUrl(view.getUrl())) return;
            view.evaluateJavascript(
                    PortalDesktopPolicy.desktopDiagnosticsScript(),
                    value -> {
                        if (isFinishing() || isDestroyed()
                                || view != portalWebView) return;
                        String diagnostics = String.valueOf(value);
                        int inner = 0;
                        try {
                            org.json.JSONObject json =
                                    new org.json.JSONObject(
                                            new org.json.JSONTokener(
                                                    diagnostics)
                                                    .nextValue()
                                                    .toString());
                            inner = json.optInt("innerWidth", 0);
                        } catch (Exception ignored) { }
                        android.util.Log.i("MukuyuDesktop",
                                "stage=" + desktopRecoveryStage
                                        + " forced=" + desktopLayoutForced
                                        + " viewW=" + view.getWidth()
                                        + " density=" + getResources()
                                                .getDisplayMetrics().density
                                        + " intercept invoked/rewritten"
                                        + "/bailed="
                                        + desktopInterceptInvoked.get()
                                        + "/" + desktopInterceptRewritten
                                                .get()
                                        + "/" + desktopInterceptBailed
                                                .get()
                                        + " " + diagnostics);
                        getSharedPreferences(DISPLAY_PREFS, MODE_PRIVATE)
                                .edit().putString(
                                        "last_desktop_diagnostics",
                                        diagnostics).apply();
                        if (PortalDesktopPolicy.isDesktopInnerWidth(inner)) {
                            desktopVerifiedThisProcess = true;
                            return;
                        }
                        int next = PortalDesktopPolicy
                                .nextDesktopRecoveryStage(inner,
                                        desktopRecoveryStage,
                                        mainFrameLoadingUrl != null);
                        if (next == desktopRecoveryStage) return;
                        desktopRecoveryStage = next;
                        if (next == 1) {
                            // Stage 1: purge SW/cache, reload once.
                            applyResponsiveViewport(view);
                            applyDesktopInitialScale(view);
                            view.clearCache(true);
                            view.evaluateJavascript(PortalDesktopPolicy
                                    .desktopRecoveryScript(), null);
                        } else if (next == 2) {
                            // Stage 2: single-mechanism meta fit
                            // (match-parent, no transform/overview)
                            // + one reload with pin installed.
                            forceDesktopLayoutWidth(view, true);
                        }
                    });
        }, 700);
    }

    private void forceDesktopLayoutWidth(WebView view) {
        forceDesktopLayoutWidth(view, false);
    }

    /**
     * Stage-2 desktop fit. Root cause of the 2026-12-23 19:11
     * screenshot (mobile single column, bottom ~30% cream): the
     * old forced canvas sized the View at 1080 PHYSICAL px
     * (540dp at density 2) x containerH/0.667, pinned meta
     * width=1080/initial-scale=1, enabled overview mode and
     * scaled the View by 0.667 -- three scale authorities.
     * Chromium's visual viewport stayed ~540x740 CSS px inside
     * a 1080x1110 CSS px canvas, so breakpoints chose mobile
     * and the portal's 100dvh shell ended 370 CSS px short of
     * the canvas bottom, painting cream below it.
     *
     * Fix: ONE mechanism. The WebView stays MATCH_PARENT inside
     * the inset-padded container (so its height is exactly the
     * visible container height), no View transform, overview
     * mode off, no setInitialScale percent, and the viewport
     * meta alone fits width=1080 at
     * initial-scale=containerDp/1080. Layout and visual
     * viewport are then both 1080 CSS px wide and
     * containerDpH/fitScale tall (Redmi: 1080x2220 CSS px
     * painting to exactly 720x1480 physical px), so desktop
     * breakpoints apply and 100dvh fills the full height.
     * Raster stays at screen resolution, so the grey-tile
     * starvation of the 2160px canvas does not return.
     */
    private void forceDesktopLayoutWidth(WebView view,
            boolean reloadOnce) {
        if (view == null || webContainer == null) return;
        desktopLayoutForced = true;
        // NOT persisted here: only a meaningful visual paint
        // earns persistence (watchdog success path).
        applyForcedDesktopGeometry(view);
        installDesktopDocumentStartScript(view);
        applyResponsiveViewport(view);
        forcedDesktopInstalled = true;
        if (reloadOnce) {
            // Escalation from a live mobile layout: meta mutation
            // after parse cannot always undo the fixed layout
            // viewport, so reload ONCE with the document-start
            // pin + intercept already describing the meta fit.
            // Bounded: stage 2 is terminal, verification after
            // this reload never reloads again.
            view.reload();
        }
    }

    /**
     * Keep the forced WebView exactly container-sized with no
     * transform, and re-pin the meta fit when the container
     * width (dp) changes. Height-only changes (keyboard,
     * insets) need no meta work: MATCH_PARENT follows the
     * container and dvh follows the visual viewport. Also
     * clears any stale 1080px-canvas layout/transform left by
     * an older build in this process (renderer replacement).
     */
    private void applyForcedDesktopGeometry(WebView view) {
        if (isFinishing() || isDestroyed()) return;
        if (webContainer == null || view == null
                || view != portalWebView
                || view.getParent() != webContainer) return;
        int widthDpNow = currentWidthDp(view);
        ViewGroup.LayoutParams existing = view.getLayoutParams();
        if (widthDpNow > 0 && widthDpNow == lastForcedCanvasWidthPx
                && existing != null
                && existing.width
                        == ViewGroup.LayoutParams.MATCH_PARENT
                && existing.height
                        == ViewGroup.LayoutParams.MATCH_PARENT
                && view.getScaleX() == 1f && view.getScaleY() == 1f) {
            // Height-only resize (keyboard/insets animation fires
            // this per frame) or repeat commit-visible: geometry
            // already exact, MATCH_PARENT follows the container.
            // Re-logging/re-pinning per frame was main-thread churn
            // behind the flashing/ANR reports.
            return;
        }
        view.setPivotX(0f);
        view.setPivotY(0f);
        if (view.getScaleX() != 1f) view.setScaleX(1f);
        if (view.getScaleY() != 1f) view.setScaleY(1f);
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null
                && (params.width != ViewGroup.LayoutParams.MATCH_PARENT
                    || params.height
                        != ViewGroup.LayoutParams.MATCH_PARENT)) {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            if (params instanceof FrameLayout.LayoutParams) {
                ((FrameLayout.LayoutParams) params).gravity =
                        android.view.Gravity.TOP
                                | android.view.Gravity.LEFT;
            }
            view.setLayoutParams(params);
        }
        view.getSettings().setLoadWithOverviewMode(
                PortalDesktopPolicy.desktopLoadWithOverviewMode());
        applyDesktopInitialScale(view);
        int containerW = webContainer.getWidth();
        int containerH = webContainer.getHeight();
        int widthDp = currentWidthDp(view);
        android.util.Log.i("MukuyuDesktop", "geometry container="
                + containerW + "x" + containerH + " widthDp="
                + widthDp + " cssViewport=1080x"
                + PortalDesktopPolicy.desktopCssViewportHeightPx(
                        widthDp, Math.round(containerH
                                / Math.max(0.1f, getResources()
                                    .getDisplayMetrics().density)))
                + " matchParent scale=1 overview=false");
        if (widthDp > 0 && widthDp != lastForcedCanvasWidthPx) {
            lastForcedCanvasWidthPx = widthDp;
            installDesktopDocumentStartScript(view);
            applyResponsiveViewport(view);
        }
    }

    private void applyResponsiveViewport(WebView view) {
        if (view == null) return;
        // Desktop canvas pinned (1080px, PortalDesktopPolicy); the
        // script's observer watches <head> (childList + content/name
        // attributes in its small subtree) so a replaced head or an
        // in-place mutated meta is re-pinned, and re-running it
        // (commit-visible, rotation) updates the pinned width
        // without stacking observers or a stale closure. No narrow
        // redesign.
        // Forced layout: meta describes the canvas (1080, or the
        // wider container width) at scale 1 and the View transform
        // is the sole fit authority; pinning a container fit
        // initial-scale here double-scaled inside the scaled view.
        view.evaluateJavascript(desktopViewportScript(view), null);
    }

    /** Applies only inside the native app; normal browser/PWA behavior is unchanged. */
    private void injectNativeAndroidPresentation(WebView view) {
        if (view == null) return;
        String script = "(function(){"
            + "window.__MUKUYU_NATIVE_ANDROID=true;"
            // Injected on started/commit/finished: after the first
            // injection the style + observer already exist, and
            // re-running the full install-prompt scan 3x per
            // navigation over the long Overview DOM was pure
            // renderer cost. The observer below catches later
            // prompts; a replaced head loses the style element,
            // which re-enables this path.
            + "if(window.__mukuyuInstallGuard&&document.getElementById('mukuyu-native-android-layout'))return;"
            + "window.addEventListener('beforeinstallprompt',function(e){e.preventDefault();e.stopImmediatePropagation();},true);"
            + "var styleId='mukuyu-native-android-layout';var style=document.getElementById(styleId);"
            + "if(!style){style=document.createElement('style');style.id=styleId;style.textContent='"
            + "html{min-width:0!important;}"
            // Paint-cost cuts for the large forced canvas: backdrop
            // blur and continuous animation/transition repaint whole
            // tiles every frame on a low-end GPU (grey blank scroll).
            + "*{backdrop-filter:none!important;-webkit-backdrop-filter:none!important;"
            + "animation:none!important;transition:none!important;"
            + "scroll-behavior:auto!important;}"
            // Fill the whole canvas height like the website: a
            // short body left the bottom half cream/blank.
            + "html,body{min-height:100%!important;}"
            + "body{min-height:100dvh!important;overflow-x:auto!important;}"
            + "[role=dialog],dialog,.modal,.modal-dialog,[class*=modal],[class*=popover]{"
            + "box-sizing:border-box!important;max-width:calc(100vw - 24px)!important;max-height:calc(100dvh - 24px - env(safe-area-inset-top) - env(safe-area-inset-bottom))!important;overflow:auto!important;}"
            // Drawer like website (360 CSS px max, never most of
            // the screen); splash fills viewport, not cropped.
            + "aside,.drawer,[class*=drawer],[class*=sidebar]{box-sizing:border-box!important;max-width:min(360px,88vw)!important;}"
            + "[class*=splash],[class*=landing],[class*=hero]{min-height:100dvh!important;max-width:100vw!important;overflow:hidden!important;}"
            + "#offline-cache-panel{position:fixed!important;right:max(12px,env(safe-area-inset-right))!important;top:max(64px,calc(env(safe-area-inset-top) + 56px))!important;bottom:auto!important;max-width:calc(100vw - 24px)!important;max-height:calc(100dvh - 88px - env(safe-area-inset-bottom))!important;overflow-y:auto!important;overscroll-behavior:contain!important;}"
            + "[role=dialog] button,dialog button,.modal button,.drawer button{max-width:100%;}"
            + "';(document.head||document.documentElement).appendChild(style);}"
            + "function hideInstallPrompt(root){var nodes=(root||document).querySelectorAll?"
            + "(root||document).querySelectorAll('[id*=install i],[class*=install i],[id*=pwa i],[class*=pwa i],[aria-label*=install i]'):[];"
            + "for(var i=0;i<nodes.length;i++){var n=nodes[i],t=(n.textContent||'').toLowerCase();"
            + "if(/add chrome shortcut|add to home screen|install (this )?(app|pwa)|progressive web app|install mukuyu/.test(t)&&!/install(ed)? (school|report|data)/.test(t))n.style.setProperty('display','none','important');}}"
            + "hideInstallPrompt();setTimeout(hideInstallPrompt,2000);if(window.__mukuyuInstallGuard)return;window.__mukuyuInstallGuard=1;var pending=false;if(window.MutationObserver)new MutationObserver(function(records){"
            // Only scan when an added node could be an install
            // prompt: the old observer ran the attribute-substring
            // query over the whole document 1s after any mutation.
            + "if(pending)return;var relevant=false;for(var i=0;i<records.length&&!relevant;i++){var added=records[i].addedNodes;for(var j=0;j<added.length;j++){var n=added[j];if(n.nodeType!==1)continue;var t=((n.id||'')+' '+(typeof n.className==='string'?n.className:'')+' '+(n.textContent||'').slice(0,120)).toLowerCase();if(/install|pwa|home screen|shortcut/.test(t)){relevant=true;break;}}}"
            + "if(!relevant)return;pending=true;setTimeout(function(){pending=false;hideInstallPrompt();},1000);"
            + "}).observe(document.body||document.documentElement,{childList:true,subtree:true});})();";
        view.evaluateJavascript(script, null);
    }

    private final class BlobDownloadBridge {
        @JavascriptInterface
        public String beginBlobSave(String capability, String reservationId, String fileName, String mimeType, long expectedBytes) {
            if (!isValidDownloadBridgeCall(capability) || reservationId == null
                || expectedBytes < 0 || expectedBytes > MAX_GENERATED_FILE_BYTES) return null;
            synchronized (blobTransferLock) {
                if (!reservationId.equals(inlineBlobFetchId) || activeBlobTransferId != null || pendingBlobFile != null
                    || pendingInlineBlobUrl != null || dataDownloadPreparing) return null;
                try {
                    activeBlobFile = File.createTempFile("mukuyu-generated-", ".tmp", getCacheDir());
                    activeBlobOutput = new FileOutputStream(activeBlobFile);
                    activeBlobTransferId = UUID.randomUUID().toString();
                    activeBlobName = DownloadFilePolicy.ensureExtension(fileName, mimeType);
                    activeBlobMime = normalizeMimeType(mimeType);
                    activeBlobExpectedBytes = expectedBytes;
                    activeBlobWrittenBytes = 0;
                    activeBlobWrittenAt = System.currentTimeMillis();
                    inlineBlobFetchId = null;
                    scheduleBlobTransferTimeoutLocked(activeBlobTransferId);
                    return activeBlobTransferId;
                } catch (Exception exception) {
                    clearActiveBlobTransferLocked(true);
                    return null;
                }
            }
        }

        @JavascriptInterface
        public boolean appendBlobChunk(String capability, String transferId, String encodedChunk) {
            if (!isValidDownloadBridgeCall(capability) || encodedChunk == null
                || encodedChunk.length() > ((MAX_BLOB_CHUNK_BYTES * 4L / 3L) + 16L)) return false;
            synchronized (blobTransferLock) {
                if (!isActiveBlobTransfer(transferId) || activeBlobOutput == null) return false;
                try {
                    byte[] chunk = Base64.decode(encodedChunk, Base64.DEFAULT);
                    if (chunk.length == 0 || chunk.length > MAX_BLOB_CHUNK_BYTES
                        || activeBlobWrittenBytes + chunk.length > activeBlobExpectedBytes) return false;
                    activeBlobOutput.write(chunk);
                    activeBlobWrittenBytes += chunk.length;
                    activeBlobWrittenAt = System.currentTimeMillis();
                    scheduleBlobTransferTimeoutLocked(transferId);
                    return true;
                } catch (Exception exception) {
                    clearActiveBlobTransferLocked(true);
                    return false;
                }
            }
        }

        @JavascriptInterface
        public boolean finishBlobSave(String capability, String transferId) {
            if (!isValidDownloadBridgeCall(capability)) return false;
            File file;
            String fileName;
            String mime;
            synchronized (blobTransferLock) {
                if (!isActiveBlobTransfer(transferId) || activeBlobOutput == null
                    || activeBlobWrittenBytes != activeBlobExpectedBytes) {
                    if (isActiveBlobTransfer(transferId)) clearActiveBlobTransferLocked(true);
                    return false;
                }
                try {
                    activeBlobOutput.flush();
                    activeBlobOutput.close();
                } catch (Exception exception) {
                    clearActiveBlobTransferLocked(true);
                    return false;
                }
                activeBlobOutput = null;
                if (activeBlobTransferTimeout != null) updateHandler.removeCallbacks(activeBlobTransferTimeout);
                activeBlobTransferTimeout = null;
                file = activeBlobFile;
                fileName = activeBlobName;
                mime = activeBlobMime;
            }
            File finished = file;
            String finishedName = fileName;
            String finishedMime = mime;
            runOnUiThread(() -> startGeneratedFileSave(finished, finishedName, finishedMime));
            return true;
        }

        @JavascriptInterface
        public void cancelBlobSave(String capability, String transferId) {
            if (!isValidDownloadBridgeCall(capability)) return;
            synchronized (blobTransferLock) {
                if (transferId != null && transferId.equals(inlineBlobFetchId)) inlineBlobFetchId = null;
                if (isActiveBlobTransfer(transferId)) clearActiveBlobTransferLocked(true);
            }
        }

        @JavascriptInterface
        public String reserveInlineBlobFetch(String capability, String url) {
            if (!isValidDownloadBridgeCall(capability) || url == null || url.length() > MAX_DATA_URL_ENCODED_CHARS + 1024) return null;
            DownloadUrlPolicy.Kind kind = DownloadUrlPolicy.classify(url);
            if (kind == DownloadUrlPolicy.Kind.BLOB) {
                if (!isTrustedUrl(url.substring("blob:".length()))) return null;
            } else if (kind != DownloadUrlPolicy.Kind.DATA) {
                return null;
            }
            String requestId = UUID.randomUUID().toString();
            synchronized (blobTransferLock) {
                if (activeBlobTransferId != null || pendingBlobFile != null || pendingInlineBlobUrl != null
                    || inlineBlobFetchId != null || dataDownloadPreparing) return null;
                inlineBlobFetchId = requestId;
            }
            scheduleInlineBlobFetchTimeout(requestId);
            return requestId;
        }

        @JavascriptInterface
        public String takePendingBlobUrl(String capability, String requestId) {
            if (!isValidDownloadBridgeCall(capability)) return null;
            String url;
            synchronized (blobTransferLock) {
                if (requestId == null || !requestId.equals(pendingInlineBlobId) || pendingInlineBlobUrl == null
                    || DownloadUrlPolicy.classify(pendingInlineBlobUrl) != DownloadUrlPolicy.Kind.BLOB
                    || !isTrustedUrl(pendingInlineBlobUrl.substring("blob:".length()))
                    || activeBlobTransferId != null || pendingBlobFile != null || inlineBlobFetchId != null || dataDownloadPreparing) return null;
                url = pendingInlineBlobUrl;
                pendingInlineBlobUrl = null;
                pendingInlineBlobId = null;
                inlineBlobFetchId = requestId;
            }
            scheduleInlineBlobFetchTimeout(requestId);
            return url;
        }

        /** Drawer "Download / update app" tab: manual fallback. */
        @JavascriptInterface
        public boolean openUpdates(String capability) {
            if (!isValidDownloadBridgeCall(capability)) return false;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) openUpdatePage();
            });
            return true;
        }

        @JavascriptInterface
        public void showMessage(String capability, String message) {
            if (!isValidDownloadBridgeCall(capability) || message == null) return;
            String displayedMessage = OfflineEnrollmentDiagnostics.messageForToast(
                message, offlineEnrollmentFailureMessage);
            if (OfflineEnrollmentDiagnostics.GENERIC_SAVE_FAILURE.equals(message)) {
                offlineEnrollmentFailureMessage = null;
            }
            String safeMessage = displayedMessage.length() > 240 ? displayedMessage.substring(0, 240) : displayedMessage;
            runOnUiThread(() -> Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show());
        }

        @JavascriptInterface
        public void showDownloadMessage(String capability, String message) {
            if (!isValidDownloadBridgeCall(capability) || message == null) return;
            String safeMessage = message.length() > 240 ? message.substring(0, 240) : message;
            runOnUiThread(() -> Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show());
        }

        @JavascriptInterface
        public String getInstallationId(String capability) {
            if (!isValidDownloadBridgeCall(capability)) return null;
            android.content.SharedPreferences preferences = getSharedPreferences(INSTALLATION_PREFS, MODE_PRIVATE);
            String existing = preferences.getString(INSTALLATION_ID_KEY, null);
            if (existing != null && existing.matches("[A-Za-z0-9_-]{16,128}")) return existing;
            String created = UUID.randomUUID().toString().replace("-", "");
            preferences.edit().putString(INSTALLATION_ID_KEY, created).apply();
            return created;
        }

        @JavascriptInterface
        public boolean saveOfflineSyncToken(String nonce, String actorId, String token) {
            offlineEnrollmentFailureMessage = null;
            if (!isTrustedPortalBridgePage()) return rejectEnrollment("untrusted page");
            if (nonce == null || !nonce.equals(workspaceCacheNonce)) return rejectEnrollment("stale page nonce");
            if (actorId == null || actorId.trim().isEmpty()) return rejectEnrollment("missing account identifier");
            if (!OfflineCacheStore.isValidOfflineSyncToken(token)) return rejectEnrollment("invalid token format");
            try { storeOrCreate(); } catch (Exception exception) {
                return rejectEnrollment("encrypted store unavailable");
            }
            if (!waitForAuthorizedWorkspace(actorId)) {
                offlineEnrollmentFailureMessage = "The encrypted account workspace is still being saved. Keep the portal open and retry in a moment.";
                android.util.Log.w("MukuyuOffline", "Enrollment was deferred because the account workspace was not readable yet.");
                return false;
            }
            try {
                offlineCacheStore.saveTokenForActor(token, actorId);
            } catch (Exception exception) {
                offlineEnrollmentFailureMessage = OfflineEnrollmentDiagnostics.forException(exception);
                android.util.Log.w("MukuyuOffline", "Automatic device enrollment credential was not saved ("
                    + exception.getClass().getSimpleName() + ").");
                return false;
            }
            try {
                schedulePeriodicSyncIfEnrolled();
                if (!ONLINE_ONLY) OfflineSyncWorker.schedule(MainActivity.this);
            } catch (RuntimeException exception) {
                android.util.Log.w("MukuyuOffline", "Enrollment token was saved, but initial sync scheduling failed ("
                    + exception.getClass().getSimpleName() + ").");
            }
            return true;
        }

        private boolean waitForAuthorizedWorkspace(String actorId) {
            for (int attempt = 0; attempt < 8; attempt++) {
                try {
                    String saved = offlineCacheStore.getAuthorizedWorkspace();
                    if (saved != null && actorId.equals(new JSONObject(saved).optString("actorId", ""))) return true;
                } catch (Exception ignored) {
                    // The workspace may still be completing its encrypted Room commit.
                }
                if (attempt < 7) SystemClock.sleep(150L);
            }
            return false;
        }

        @JavascriptInterface
        public boolean hasOfflineSyncToken(String nonce, String actorId) {
            if (!isTrustedPortalBridgePage() || nonce == null || !nonce.equals(workspaceCacheNonce)
                || actorId == null || actorId.trim().isEmpty()) return false;
            try { storeOrCreate(); } catch (Exception exception) { return false; }
            try {
                String token = offlineCacheStore.getTokenForActor(actorId);
                return token != null && !token.trim().isEmpty();
            } catch (Exception exception) {
                android.util.Log.w("MukuyuOffline", "Saved enrollment credential could not be checked ("
                    + exception.getClass().getSimpleName() + ").");
                return false;
            }
        }

        @JavascriptInterface
        public String getOfflineEnrollmentFailureMessage(String nonce) {
            if (!isTrustedPortalBridgePage() || nonce == null || !nonce.equals(workspaceCacheNonce)) return null;
            String message = offlineEnrollmentFailureMessage;
            offlineEnrollmentFailureMessage = null;
            return message;
        }

        private boolean rejectEnrollment(String reason) {
            offlineEnrollmentFailureMessage = OfflineEnrollmentDiagnostics.forRejection(reason);
            android.util.Log.w("MukuyuOffline", "Automatic device enrollment was rejected (" + reason + ").");
            return false;
        }

        @JavascriptInterface
        public boolean cacheWorkspaceSnapshot(String nonce, String actorId, String workspaceJson) {
            offlineEnrollmentFailureMessage = null;
            if (!isTrustedPortalBridgePage()) {
                offlineEnrollmentFailureMessage = OfflineEnrollmentDiagnostics.forRejection("untrusted page");
                return false;
            }
            if (nonce == null || !nonce.equals(workspaceCacheNonce)) {
                offlineEnrollmentFailureMessage = OfflineEnrollmentDiagnostics.forRejection("stale page nonce");
                return false;
            }
            if (actorId == null || actorId.trim().isEmpty()) {
                offlineEnrollmentFailureMessage = OfflineEnrollmentDiagnostics.forRejection("missing account identifier");
                return false;
            }
            if (workspaceJson == null) {
                offlineEnrollmentFailureMessage = "The school portal did not provide authorized records. Reload the portal and retry while online.";
                return false;
            }
            if (workspaceJson.getBytes(StandardCharsets.UTF_8).length > AuthorizedWorkspaceValidator.MAX_BYTES) {
                offlineEnrollmentFailureMessage = "The authorized school records are too large for the phone's safe offline cache limit.";
                return false;
            }
            try { storeOrCreate(); } catch (Exception exception) {
                offlineEnrollmentFailureMessage = OfflineEnrollmentDiagnostics.forRejection("encrypted store unavailable");
                return false;
            }
            long cacheGeneration = workspaceCacheNonceGeneration;
            try {
                // The website must receive confirmation only after encrypted Room has committed.
                offlineCacheStore.saveAuthorizedWorkspace(actorId, workspaceJson, cacheGeneration);
                // Token and workspace handoffs can complete in either order. Scheduling again
                // after the workspace commit closes the race where an earlier worker saw no cache.
                schedulePeriodicSyncIfEnrolled();
                try {
                    if (!ONLINE_ONLY) OfflineSyncWorker.schedule(MainActivity.this);
                } catch (RuntimeException exception) {
                    android.util.Log.w("MukuyuOffline", "Workspace was saved, but immediate sync scheduling failed ("
                        + exception.getClass().getSimpleName() + ").");
                }
                // A committed authorized workspace is proof of an online
                // login: auto-initialise native offline mode now, with
                // no manual Offline tap (AutoInitPolicy decides).
                maybeAutoInitOffline(actorId);
                return true;
            } catch (Exception exception) {
                offlineEnrollmentFailureMessage = OfflineEnrollmentDiagnostics.forException(exception);
                android.util.Log.w("MukuyuOffline", "Authorized workspace cache was rejected or not saved ("
                    + exception.getClass().getSimpleName() + ").");
                return false;
            }
        }

        @JavascriptInterface
        public boolean cacheAuthorizedModule(String nonce, String actorId, String moduleKey, String moduleJson) {
            if (!isTrustedPortalBridgePage()
                || nonce == null || !nonce.equals(workspaceCacheNonce)
                || actorId == null || moduleKey == null || moduleJson == null
                || moduleJson.getBytes(StandardCharsets.UTF_8).length > 4 * 1024 * 1024
                || syncExecutor.isShutdown()) return false;
            try { storeOrCreate(); } catch (Exception exception) { return false; }
            long cacheGeneration = workspaceCacheNonceGeneration;
            try {
                // JavascriptInterface methods run off the UI thread. Persist synchronously so
                // the website receives true only after encrypted Room accepted the module.
                offlineCacheStore.saveAuthorizedModule(actorId, moduleKey, moduleJson, cacheGeneration);
                return true;
            } catch (Exception exception) {
                android.util.Log.w("MukuyuOffline", "Authorized module cache was rejected or not saved ("
                    + exception.getClass().getSimpleName() + ").");
                return false;
            }
        }

        @JavascriptInterface
        public String getAuthorizedModule(String nonce, String actorId, String moduleKey, long maxAgeMs) {
            if (!isTrustedPortalBridgePage()
                || nonce == null || !nonce.equals(workspaceCacheNonce)
                || actorId == null || moduleKey == null) return null;
            try { storeOrCreate(); } catch (Exception exception) { return null; }
            try {
                return offlineCacheStore.getAuthorizedModule(actorId, moduleKey, Math.min(maxAgeMs, 7L * 24L * 60L * 60L * 1000L));
            } catch (Exception exception) {
                android.util.Log.w("MukuyuOffline", "Authorized module cache could not be read ("
                    + exception.getClass().getSimpleName() + ").");
                return null;
            }
        }
    }

    private String sanitizeFilename(String name) {
        return DownloadFilePolicy.sanitizeFilename(name);
    }

    /**
     * Upload chooser built from the accept list ourselves: extension
     * entries (accept=".csv,.pdf") become real MIME types, multiple
     * selection is preserved, and capture/image inputs also offer the
     * camera (previously capture was ignored and uploads from a popup
     * window returned false and did nothing).
     */
    private Intent buildFileChooserIntent(WebChromeClient.FileChooserParams params) {
        String[] acceptTypes = params == null ? null : params.getAcceptTypes();
        java.util.List<String> mimes = DownloadFilePolicy.acceptTypesToMimeTypes(acceptTypes);
        Intent content = new Intent(Intent.ACTION_GET_CONTENT);
        content.addCategory(Intent.CATEGORY_OPENABLE);
        if (mimes.size() == 1) {
            content.setType(mimes.get(0));
        } else {
            content.setType("*/*");
            if (!mimes.isEmpty()) {
                content.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[0]));
            }
        }
        content.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,
            params != null && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE);
        content.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        boolean wantsCapture = params != null && params.isCaptureEnabled();
        boolean allowsImages = DownloadFilePolicy.acceptAllowsImages(acceptTypes);
        Intent camera = null;
        if (wantsCapture || allowsImages) {
            camera = buildCameraCaptureIntent();
        }
        if (wantsCapture && camera != null) return camera;
        Intent chooser = Intent.createChooser(content, "Choose a file");
        if (camera != null) {
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camera});
        }
        return chooser;
    }

    private Intent buildCameraCaptureIntent() {
        try {
            File dir = new File(getCacheDir(), "captures");
            if (!dir.exists() && !dir.mkdirs()) return null;
            pendingCameraFile = File.createTempFile("mukuyu-photo-", ".jpg", dir);
            pendingCameraUri = FileProvider.getUriForFile(this,
                getPackageName() + ".fileprovider", pendingCameraFile);
            Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            camera.putExtra(MediaStore.EXTRA_OUTPUT, pendingCameraUri);
            camera.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return camera;
        } catch (Exception exception) {
            clearPendingCameraCapture(true);
            return null;
        }
    }

    private void clearPendingCameraCapture(boolean deleteFile) {
        if (deleteFile && pendingCameraFile != null) pendingCameraFile.delete();
        pendingCameraFile = null;
        pendingCameraUri = null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OFFLINE_DEVICE_UNLOCK) {
            if (resultCode == RESULT_OK) {
                // Cache-only: no workspace JSON travels in an intent.
                startActivity(new Intent(this, NativePortalActivity.class));
            }
            finish();
            return;
        }
        if (requestCode == REQUEST_PICK_FILES) {
            if (filePathCallback != null) {
                Uri[] results = resultCode == RESULT_OK && data != null
                    ? WebChromeClient.FileChooserParams.parseResult(resultCode, data) : null;
                if ((results == null || results.length == 0)
                        && resultCode == RESULT_OK && pendingCameraUri != null
                        && pendingCameraFile != null && pendingCameraFile.length() > 0) {
                    // Camera apps return no data Uri; the photo is at
                    // the FileProvider Uri we handed them.
                    results = new Uri[]{pendingCameraUri};
                    pendingCameraFile = null;
                    pendingCameraUri = null;
                } else {
                    clearPendingCameraCapture(true);
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            } else {
                clearPendingCameraCapture(true);
            }
            return;
        }
        if (requestCode == REQUEST_SAVE_FILE) {
            File file;
            String mime;
            synchronized (blobTransferLock) {
                file = pendingBlobFile;
                mime = pendingBlobMime;
                pendingBlobFile = null;
                pendingBlobMime = null;
                pendingBlobName = null;
            }
            if (resultCode != RESULT_OK || data == null || data.getData() == null || file == null) {
                if (file != null) file.delete();
                return;
            }
            Uri target = data.getData();
            String savedMime = mime;
            downloadExecutor.execute(() -> {
                boolean saved = false;
                try (InputStream input = new java.io.FileInputStream(file);
                     OutputStream output = getContentResolver().openOutputStream(target, "w")) {
                    if (output == null) throw new IOException("No output stream");
                    byte[] buffer = new byte[16 * 1024];
                    int read;
                    while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                    output.flush();
                    saved = true;
                } catch (Exception ignored) {
                } finally {
                    file.delete();
                }
                boolean success = saved;
                runOnUiThread(() -> {
                    if (!success) {
                        Toast.makeText(MainActivity.this, "Could not save the selected file. Check available storage and try again.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    Toast.makeText(MainActivity.this, "File saved.", Toast.LENGTH_SHORT).show();
                    if (DownloadFilePolicy.isPdf(null, savedMime)) {
                        openPdfViewer(target);
                    } else {
                        Intent open = new Intent(Intent.ACTION_VIEW);
                        open.setDataAndType(target, normalizeMimeType(savedMime));
                        open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        try {
                            startActivity(Intent.createChooser(open, "Open file with"));
                        } catch (Exception exception) {
                            Toast.makeText(MainActivity.this,
                                "Saved. Install an app that can open this file type to view it.",
                                Toast.LENGTH_LONG).show();
                        }
                    }
                });
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_STORAGE_PERMISSION) return;

        String url = pendingDownloadUrl;
        String userAgent = pendingDownloadUserAgent;
        String contentDisposition = pendingDownloadDisposition;
        String mimeType = pendingDownloadMimeType;
        pendingDownloadUrl = null;
        pendingDownloadUserAgent = null;
        pendingDownloadDisposition = null;
        pendingDownloadMimeType = null;

        if (url == null) return;
        if (grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            enqueueDownloadWithPermission(url, userAgent, contentDisposition, mimeType);
        } else {
            Toast.makeText(this, "Storage permission was denied. To save downloads on Android 6–9, enable Storage permission for Mukuyu in app settings, then retry.", Toast.LENGTH_LONG).show();
        }
    }

    // Fullscreen toggle restored without the removed bottom bar:
    // it lives in the options menu (Menu key / openOptionsMenu),
    // mirroring the offline drawer's Full screen row.
    private static final int MENU_FULLSCREEN = 7001;
    private static final int MENU_UPDATES = 7002; private static final int MENU_REFRESH = 7003; private static final int MENU_DOWNLOADS = 7004; private static final int MENU_IAN_TECH_AI = 7005;

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, MENU_FULLSCREEN, 0,
                fullscreen ? "Exit full screen" : "Full screen");
        menu.add(0, MENU_REFRESH, 1, "Refresh portal"); menu.add(0, MENU_DOWNLOADS, 2, "Downloads"); menu.add(0, MENU_UPDATES, 3, "Download / update app"); menu.add(0, MENU_IAN_TECH_AI, 4, "Ian Tech AI chat");
        return true;
    }

    @Override public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem item = menu.findItem(MENU_FULLSCREEN);
        if (item != null) {
            item.setTitle(fullscreen
                    ? "Exit full screen" : "Full screen");
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_FULLSCREEN) {
            setFullscreen(!fullscreen);
            return true;
        }
        if (item.getItemId() == MENU_REFRESH) { refreshPortal(); return true; } if (item.getItemId() == MENU_DOWNLOADS) { openDownloads(); return true; } if (item.getItemId() == MENU_IAN_TECH_AI) { openIanTechAi(); return true; } if (item.getItemId() == MENU_UPDATES) {
            openUpdatePage();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        // Keyboard/hardware-key use is portal use: it resets the
        // offline-setup idle deferral just like touch.
        noteUserInteraction();
        if (event.getKeyCode() == KeyEvent.KEYCODE_MENU
                && event.getAction() == KeyEvent.ACTION_DOWN) {
            openOptionsMenu();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void setFullscreen(boolean enabled) {
        fullscreen = enabled;
        topBar.setVisibility(View.GONE);
        invalidateOptionsMenu();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                if (enabled) {
                    controller.hide(WindowInsets.Type.systemBars());
                    controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    controller.show(WindowInsets.Type.systemBars());
                }
            }
            appRoot.requestApplyInsets();
        } else if (enabled) {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            // Restore the full configureSystemBars flag set, not
            // just LAYOUT_STABLE, or pre-API-30 devices keep stale
            // insets padding and clip the portal header/drawer.
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (appRoot != null) appRoot.requestApplyInsets();
        // Container size changed: refit desktop geometry/viewport.
        if (portalWebView != null) postDesktopRefit(portalWebView);
    }

    private void loadPortalHome() {
        closeLoginPopup();
        portalMainFrameRetried = false;
        nativeOfflineRouteOpened = false;
        reconnectRestoreFailed = false;
        lastSslPanelKey = null;
        // Home preserves the current/last/persisted host (per-host
        // session) and any still-requested route.
        String homeUrl = pendingDeepLinkUrl != null ? pendingDeepLinkUrl
                : PortalRoutePolicy.homeUrl(
                        portalWebView == null ? null : portalWebView.getUrl(),
                        lastTrustedPortalUrl, requestedPortalRoute,
                        persistedPortalHost());
        String urlToLoad = OfflineSupport.decidePortalUrl(this, offlineCacheStore, homeUrl);
        if (urlToLoad == null) {
            showOfflineError(PortalFallbackPolicy.unreachableMessage(
                    isNetworkAvailable(), isEnrolledReady()));
            return;
        }
        offlinePanel.setVisibility(View.GONE);
        portalWebView.setVisibility(View.VISIBLE);
        portalWebView.loadUrl(urlToLoad);
    }

    /** Refresh reloads the page being viewed (not the home page). */
    private void refreshPortal() {
        WebView current = popupWebView != null ? popupWebView : portalWebView;
        String currentUrl = current == null ? null : current.getUrl();
        if (current != null && (isTrustedUrl(currentUrl)
                || PortalOriginPolicy.isTrustedPopupAuthUrl(currentUrl))
                && offlinePanel.getVisibility() != View.VISIBLE) {
            current.reload();
            return;
        }
        retryPortal();
    }

    private void retryPortal() {
        portalMainFrameRetried = false;
        nativeOfflineRouteOpened = false;
        offlineFallbackOpened = false;
        reconnectRestoreFailed = false;
        lastSslPanelKey = null;
        // Retry preserves current page / requested route / host;
        // switching host would drop the per-host session.
        String retryUrl = pendingDeepLinkUrl != null ? pendingDeepLinkUrl
                : PortalRoutePolicy.retryUrl(
                        portalWebView == null ? null : portalWebView.getUrl(),
                        lastTrustedPortalUrl, requestedPortalRoute,
                        persistedPortalHost());
        String urlToLoad = OfflineSupport.decidePortalUrl(
                this, offlineCacheStore, retryUrl);
        if (urlToLoad == null) {
            // Explicit Retry is a portal action, not consent to open
            // legacy records: panel offers the offline tap.
            showOfflineError(PortalFallbackPolicy.unreachableMessage(
                    isNetworkAvailable(), isEnrolledReady()));
            return;
        }
        portalWebView.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
        offlinePanel.setVisibility(View.GONE);
        portalWebView.setVisibility(View.VISIBLE);
        portalWebView.loadUrl(urlToLoad);
    }

    /**
     * Visible entry to native offline provisioning/status. The setup
     * screen checks server enrolment automatically, shows the plain
     * gate status when closed, and only enrols (sign-in + PIN + first
     * sync) when the server and encryption gates both allow it.
     * Legacy WebView behaviour is unchanged while not enrolled.
     */
    private void openOfflineSetup() {
        // Manual open supersedes any deferred automatic open:
        // cancel it so returning to the portal cannot be followed
        // by a second, surprise setup launch.
        cancelDeferredAutoInitSetup();
        Intent setup = new Intent(this,
            com.mukuyujuniorschool.portal.provisioning.OfflineSetupActivity.class);
        setup.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(setup);
    }

    /** Cancel the deferred setup callback and forget its account. */
    private void cancelDeferredAutoInitSetup() {
        updateHandler.removeCallbacks(deferredAutoInitSetup);
        pendingAutoInitAccountId = null;
    }

    /** (Re)post the deferred setup check after a full idle stretch. */
    private void scheduleDeferredAutoInitSetup() {
        updateHandler.removeCallbacks(deferredAutoInitSetup);
        updateHandler.postDelayed(deferredAutoInitSetup,
                PortalDesktopPolicy.OFFLINE_SETUP_IDLE_MS);
    }

    private void noteUserInteraction() {
        lastUserTouchAtMs = android.os.SystemClock.elapsedRealtime();
    }

    /**
     * Automatic offline initialisation after an online login is
     * detected (trusted workspace handoff committed). No manual
     * Offline tap/pairing: READY devices just sync, interrupted
     * downloads resume with the stored token, and a first enrolment
     * opens setup by itself (PIN choice + password once — the native
     * device token cannot be minted from the WebView session; see
     * AutoInitPolicy). Fires once per account per process so portal
     * refreshes never nag; a different enrolled account is preserved
     * untouched. Bridge thread safe: hops to the UI thread.
     */
    private void maybeAutoInitOffline(final String detectedAccountId) {
        maybeAutoInitOffline(detectedAccountId, false);
    }

    private void maybeAutoInitOffline(final String detectedAccountId,
            boolean deferralElapsed) {
        if (ONLINE_ONLY) return;
        if (detectedAccountId == null) return;
        latestDetectedAccountId = detectedAccountId;
        if (pendingAutoInitAccountId != null
                && !detectedAccountId.equals(
                        pendingAutoInitAccountId)) {
            // A different account signed in while setup was
            // deferred for the previous one: cancel the stale
            // deferral whatever this account's action turns out
            // to be (ready/mismatch/wait included).
            cancelDeferredAutoInitSetup();
        }
        if (!deferralElapsed
                && detectedAccountId.equals(autoInitTriggeredFor)) return;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()
                    || detectedAccountId.equals(autoInitTriggeredFor)) return;
            com.mukuyujuniorschool.portal.provisioning.ProvisioningState state =
                    new com.mukuyujuniorschool.portal.provisioning
                            .ProvisioningState(this);
            com.mukuyujuniorschool.portal.provisioning.AutoInitPolicy.Action action =
                    com.mukuyujuniorschool.portal.provisioning.AutoInitPolicy
                            .decide(state.stage, state.accountId,
                                    detectedAccountId, isNetworkAvailable());
            switch (action) {
                case ALREADY_READY:
                    autoInitTriggeredFor = detectedAccountId;
                    // Trusted online login just proved the user: cache
                    // the scoped offline session again (12h TTL), so
                    // going offline later opens records directly
                    // instead of demanding the PIN after every online
                    // sign-in. Background sync alone never does this;
                    // only this user-present handoff. Fails closed
                    // inside if scope/authorisation do not match.
                    if (!startupExecutor.isShutdown()) {
                        final String readyRole = state.role;
                        startupExecutor.execute(() -> {
                            try {
                                com.mukuyujuniorschool.portal.offlineauth
                                        .OfflineAuthManager auth =
                                        new com.mukuyujuniorschool.portal
                                                .offlineauth.OfflineAuthManager(
                                        new com.mukuyujuniorschool.portal
                                                .offlineauth
                                                .SharedPreferencesOfflineAuthStorage(
                                                        MainActivity.this),
                                        new com.mukuyujuniorschool.portal
                                                .offlineauth.KeystoreOuterWrap(),
                                        new com.mukuyujuniorschool.portal
                                                .offlineauth.AndroidAuthClock());
                                // Renew the authorisation window first:
                                // establishSession fails closed when it
                                // has lapsed, even though the user just
                                // signed in online successfully.
                                if (auth.recordServerContact(
                                        detectedAccountId,
                                        System.currentTimeMillis(),
                                        com.mukuyujuniorschool.portal
                                                .offlineauth.RoleCategory
                                                .fromRoleName(readyRole))) {
                                    auth.establishSession(detectedAccountId,
                                            null, readyRole);
                                }
                            } catch (RuntimeException ignored) {
                                // PIN unlock remains the fallback.
                            }
                        });
                    }
                    if (com.mukuyujuniorschool.portal.sync.NativeSyncFlags
                            .fromContext(this).engineEnabled()) {
                        com.mukuyujuniorschool.portal.sync.SyncScheduler
                                .scheduleSyncSoon(this);
                    }
                    break;
                case RESUME_BOOTSTRAP:
                case OPEN_SETUP: {
                    if (!deferralElapsed) {
                        // Never yank the user out of the portal they
                        // just signed into: open setup only after a
                        // foreground idle stretch (see runnable).
                        if (detectedAccountId.equals(
                                pendingAutoInitAccountId)) break;
                        pendingAutoInitAccountId = detectedAccountId;
                        noteUserInteraction();
                        scheduleDeferredAutoInitSetup();
                        break;
                    }
                    autoInitTriggeredFor = detectedAccountId;
                    Intent setup = new Intent(this,
                            com.mukuyujuniorschool.portal.provisioning
                                    .OfflineSetupActivity.class);
                    setup.putExtra(com.mukuyujuniorschool.portal.provisioning
                            .OfflineSetupActivity.EXTRA_AUTO_INIT, true);
                    setup.putExtra(com.mukuyujuniorschool.portal.provisioning
                            .OfflineSetupActivity.EXTRA_DETECTED_ACCOUNT_ID,
                            detectedAccountId);
                    setup.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(setup);
                    break;
                }
                case ACCOUNT_MISMATCH:
                    // Single active account per device: keep the
                    // enrolled account's READY data/PIN/outbox intact.
                    autoInitTriggeredFor = detectedAccountId;
                    android.util.Log.w("MukuyuOffline",
                            "Auto-init skipped: another account is enrolled "
                                    + "on this device.");
                    break;
                case WAIT:
                default:
                    // Offline: leave untriggered so the next online
                    // login fires it.
                    break;
            }
        });
    }

    private void openUpdatePage() {
        startActivity(new Intent(this, UpdatesActivity.class));
    }

    private void requestNotificationPermissionSafely() {
        if (Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS_PERMISSION);
        }
    }

    private void openOfflineFallback() {
        if (isFinishing() || isDestroyed() || offlineFallbackOpened) return;
        // Legacy cached workspace: same device-credential gate as the
        // cold-start native-portal path; a portal failure alone never
        // opens cached school records.
        if (isOfflineDeviceUnlockRequired()) {
            requestOfflineDeviceUnlock();
            return;
        }
        offlineFallbackOpened = true;
        if (syncExecutor.isShutdown()) {
            showOfflineError(PortalFallbackPolicy.unreachableMessage(
                    isNetworkAvailable(), isEnrolledReady()));
            return;
        }
        syncExecutor.execute(() -> {
            boolean hasWorkspace = false;
            try { hasWorkspace = storeOrCreate().getAuthorizedWorkspace() != null; }
            catch (Exception ignored) { }
            final boolean openNative = hasWorkspace;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!openNative) {
                    showOfflineError(PortalFallbackPolicy.unreachableMessage(
                            isNetworkAvailable(), isEnrolledReady()));
                    return;
                }
                startActivity(new Intent(MainActivity.this, NativePortalActivity.class));
                finish();
            });
        });
    }

    private void beginOfflineSync() {
        if (syncInProgress) return;
        if (!OfflineSupport.allowNetworkCall(this, offlineCacheStore, OfflineSupport.Feature.SYNC)) {
            Toast.makeText(this, OfflineSupport.offlineMessage(OfflineSupport.Feature.SYNC), Toast.LENGTH_LONG).show();
            retryPortal();
            return;
        }
        // Token/workspace verification happens inside performOfflineSync
        // on the sync executor; decrypting here blocked the main thread.
        performOfflineSync(null);
    }

    private void performOfflineSync(String ignoredLegacyEnrollmentHint) {
        performOfflineSync(null, false);
    }

    private void performOfflineSync(String ignoredLegacyEnrollmentHint, boolean backgroundRefresh) {
        if (syncInProgress) return;
        syncInProgress = true;
        if (!backgroundRefresh) {
            syncProgressDialog = ProgressDialog.show(this, "Syncing school data", "Checking pending mark edits and downloading the approved records securely…", true, false);
        }
        syncExecutor.execute(() -> {
            try { storeOrCreate(); } catch (Exception exception) {
                runOnUiThread(() -> {
                    syncInProgress = false;
                    if (syncProgressDialog != null) {
                        syncProgressDialog.dismiss();
                        syncProgressDialog = null;
                    }
                    if (!backgroundRefresh) Toast.makeText(MainActivity.this,
                        "The local offline database is unavailable. No local records were deleted.",
                        Toast.LENGTH_LONG).show();
                });
                return;
            }
            String errorMessage = null;
            int learnerCount = 0;
            int unresolvedCount = 0;
            String syncAttemptAt = null;
            boolean syncResultCommitted = false;
            try {
                syncAttemptAt = offlineCacheStore.recordSyncStarted();
                String workspaceJson = offlineCacheStore.getAuthorizedWorkspace();
                if (workspaceJson == null) throw new java.io.IOException("Sign in online once to prepare an authorized account workspace.");
                String actorId = new JSONObject(workspaceJson).optString("actorId", "");
                if (actorId.isEmpty()) throw new java.io.IOException("The authorized account identifier is missing.");
                String token = offlineCacheStore.getTokenForActor(actorId);
                if (token == null || token.isEmpty()) throw new java.io.IOException("Sign in online once to enroll this phone automatically.");
                JSONObject syncRequest = new JSONObject();
                JSONArray queuedChanges = offlineCacheStore.getSyncChanges();
                syncRequest.put("changes", queuedChanges);
                JSONObject syncResponse;
                try {
                    syncResponse = postSyncJson("/api/offline-sync", syncRequest, token);
                } catch (SyncHttpException exception) {
                    if (exception.statusCode == 401) {
                        offlineCacheStore.clearToken();
                        throw new java.io.IOException("This phone's offline authorization was revoked. Its saved offline snapshot was kept. Sign in online again to request authorization.", exception);
                    }
                    throw exception;
                }
                JSONObject snapshot = syncResponse.optJSONObject("snapshot");
                if (snapshot == null) throw new java.io.IOException("The school server returned no offline data snapshot.");
                OfflineSnapshotValidator.validate(snapshot);
                JSONArray applied = syncResponse.optJSONArray("applied");
                JSONArray conflicts = syncResponse.optJSONArray("conflicts");
                if (applied == null || conflicts == null) throw new java.io.IOException("The school server returned an incomplete sync result. Local edits were preserved.");
                SimpleDateFormat timestampFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                timestampFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                String timestamp = timestampFormat.format(new Date());
                offlineCacheStore.applySyncResult(actorId, token, snapshot, applied, conflicts, timestamp);
                syncResultCommitted = true;
                learnerCount = snapshot.optJSONArray("learners").length();
                unresolvedCount = offlineCacheStore.pendingOperationCount();
            } catch (Exception exception) {
                if (syncAttemptAt != null && !syncResultCommitted) offlineCacheStore.recordSyncFailure(syncAttemptAt);
                errorMessage = exception.getMessage() == null ? "Synchronization failed. Check the connection and retry." : exception.getMessage();
            } finally {
                if (isFinishing() || isDestroyed()) offlineCacheStore.close();
            }
            final String finalError = errorMessage;
            final int finalLearnerCount = learnerCount;
            final int finalUnresolvedCount = unresolvedCount;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                syncInProgress = false;
                if (syncProgressDialog != null) {
                    syncProgressDialog.dismiss();
                    syncProgressDialog = null;
                }
                if (finalError == null) {
                    if (!backgroundRefresh) {
                        if (finalUnresolvedCount > 0) {
                            Toast.makeText(this, "School snapshot checked. " + finalUnresolvedCount + " mark change(s) remain pending or conflicted. They remain preserved for review in the normal school portal workflow; no unresolved edit was treated as accepted.", Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(this, "School snapshot updated; sync queue is clear. " + finalLearnerCount + " learners cached.", Toast.LENGTH_LONG).show();
                        }
                    }
                    if (!ONLINE_ONLY) OfflineSyncWorker.schedule(MainActivity.this);
                    refreshConnectionStatus();
                } else if (!backgroundRefresh) {
                    Toast.makeText(this, finalError, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private JSONObject postSyncJson(String path, JSONObject payload, String token) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(PORTAL_URL + path.substring(1));
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(75_000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Cache-Control", "no-store");
            if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
            byte[] request = payload.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(request.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(request); }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            String responseText;
            try {
                responseText = stream == null ? "" : readBoundedResponse(stream, 8 * 1024 * 1024);
            } catch (java.io.IOException error) {
                if (status >= 200 && status < 300) throw error;
                responseText = "";
            }
            if (status < 200 || status >= 300) {
                String message = "School sync failed (HTTP " + status + ").";
                if (!responseText.trim().isEmpty()) {
                    try {
                        message = new JSONObject(responseText).optString("error", message);
                    } catch (org.json.JSONException ignored) {
                        // Proxies may return HTML or plain text; preserve the HTTP status for recovery.
                    }
                }
                throw new SyncHttpException(status, message);
            }
            return new JSONObject(responseText);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String readBoundedResponse(InputStream input, int maxBytes) throws java.io.IOException {
        if (input == null) throw new java.io.IOException("The school server returned an empty response.");
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) throw new java.io.IOException("The offline snapshot exceeds the phone safety limit. Reduce the synced data set and retry.");
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void showOfflineError(String message) {
        loadingProgress.setVisibility(View.INVISIBLE);
        loadingOverlay.setVisibility(View.GONE);
        offlineMessage.setText(message);
        if (offlinePanelButton != null) {
            offlinePanelButton.setText(ONLINE_ONLY ? "Saved downloads"
                    : (isEnrolledReady()
                            ? "Open offline app" : "Offline setup"));
        }
        offlinePanel.setVisibility(View.VISIBLE);
        portalWebView.setVisibility(View.GONE);
        refreshConnectionStatus();
    }

    /**
     * True when downloaded records may open offline on this device:
     * verified READY, or an earlier READY (shell enabled) whose
     * stage a later failed refresh knocked to FAILED/BOOTSTRAP
     * while records + PIN remain. Cold-start airplane routing,
     * failure fallback and the panel button all use this, so a
     * failed online refresh can never strand the offline app.
     * The cached-session/PIN gate in OfflineSetupActivity and the
     * shell still decides who may actually open the records.
     */
    private boolean isEnrolledReady() {
        try {
            com.mukuyujuniorschool.portal.provisioning.ProvisioningState state =
                    new com.mukuyujuniorschool.portal.provisioning
                            .ProvisioningState(this);
            String pinAccountId = new com.mukuyujuniorschool.portal
                    .offlineauth.OfflineAuthManager(
                    new com.mukuyujuniorschool.portal.offlineauth
                            .SharedPreferencesOfflineAuthStorage(this),
                    new com.mukuyujuniorschool.portal.offlineauth
                            .KeystoreOuterWrap(),
                    new com.mukuyujuniorschool.portal.offlineauth
                            .AndroidAuthClock())
                    .enrolledAccountIdOrNull();
            return state.canOpenDownloadedRecordsOffline(
                    com.mukuyujuniorschool.portal.shell.ShellFlags
                            .fromContext(this).shellEnabled(),
                    pinAccountId);
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Main-frame portal failure routing (PortalFallbackPolicy): retry
     * once while the network is validated, then open native offline
     * when enrolled/legacy records exist, else the honest panel.
     * Legacy workspace behaviour (openOfflineFallback) is preserved
     * for devices without a READY native enrolment.
     */
    private void handlePortalLoadFailure(String message, String failedUrl,
            PortalFallbackPolicy.FailureKind kind) {
        if (isFinishing() || isDestroyed()) return;
        if (reconnectRestorePending) {
            // The reconnect restore itself failed: panel once, no
            // auto-open loop. Manual Retry/Home clears the flag.
            reconnectRestorePending = false;
            reconnectRestoreFailed = true;
            showOfflineError(message);
            return;
        }
        boolean enrolledReady = !ONLINE_ONLY && isEnrolledReady();
        if (ONLINE_ONLY) {
            // Retry-once preserved; never open native offline.
            handlePortalLoadFailureChecked(message, failedUrl, kind,
                    false, false);
            return;
        }
        if (!enrolledReady) {
            // Usable check is heavy; do it off-thread then re-enter.
            checkUsableOfflineAsync(usable -> handlePortalLoadFailureChecked(
                    message, failedUrl, kind, enrolledReady, usable));
            return;
        }
        handlePortalLoadFailureChecked(message, failedUrl, kind,
                enrolledReady, enrolledReady);
    }
    private void handlePortalLoadFailureChecked(String message, String failedUrl,
            PortalFallbackPolicy.FailureKind kind, boolean enrolledReady,
            boolean usable) {
        if (isFinishing() || isDestroyed()) return;
        PortalFallbackPolicy.Action action = PortalFallbackPolicy.decide(
                kind, portalMainFrameRetried, isNetworkAvailable(),
                enrolledReady, usable);
        switch (action) {
            case RETRY_ONCE:
                portalMainFrameRetried = true;
                offlinePanel.setVisibility(View.GONE);
                portalWebView.setVisibility(View.VISIBLE);
                loadingOverlay.setVisibility(View.VISIBLE);
                portalWebView.loadUrl(isTrustedUrl(failedUrl)
                        ? failedUrl
                        : PortalRoutePolicy.retryUrl(null,
                                lastTrustedPortalUrl, requestedPortalRoute,
                                persistedPortalHost()));
                break;
            case OPEN_NATIVE_OFFLINE:
                showOfflineError(message);
                openNativeOfflineOrSetup();
                break;
            case SHOW_PANEL:
            default:
                showOfflineError(message);
                break;
        }
    }

    /**
     * Open the native offline surface: READY enrolment goes to the
     * native shell (or offline setup, which re-enables flags and
     * offers the shell, if the shell flag is somehow off); a legacy
     * validated workspace keeps the existing NativePortalActivity
     * fallback; otherwise offline setup/status.
     */
    private void openNativeOfflineOrSetup() {
        if (ONLINE_ONLY) {
            showOfflineError("No internet connection. This app works "
                    + "purely online — connect and tap Try again. "
                    + "Downloads already saved stay on this phone.");
            return;
        }
        if (isFinishing() || isDestroyed() || nativeOfflineRouteOpened) return;
        if (isEnrolledReady()) {
            nativeOfflineRouteOpened = true;
            // READY + portal failure must not bypass the offline-auth
            // gate: OfflineSetupActivity validates the live session
            // or asks for the PIN before opening the shell, which
            // re-validates before creating its data gateway.
            openOfflineSetup();
            return;
        }
        checkUsableOfflineAsync(usable -> {
            if (usable) { openOfflineFallback(); return; }
            nativeOfflineRouteOpened = true;
            openOfflineSetup();
        });
    }

    private boolean isNetworkAvailable() {
        return com.mukuyujuniorschool.portal.sync.ConnectivityWatcher
                .hasValidatedInternet(this);
    }

    /**
     * Cause-specific failure text (no internet vs server unreachable vs
     * timeout vs sign-in expired), instead of one generic "offline"
     * message for every failure. WebView error codes: -8 timeout,
     * -2 host lookup, -6 connect.
     */
    private String distinctFailureMessage(int webViewErrorCode,
                                          int httpStatus) {
        com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine
                .FailureKind kind;
        if (httpStatus != 0) {
            kind = com.mukuyujuniorschool.portal.sync
                    .ConnectivityStateMachine.classify(null, httpStatus,
                            isNetworkAvailable());
        } else if (!isNetworkAvailable()) {
            kind = com.mukuyujuniorschool.portal.sync
                    .ConnectivityStateMachine.FailureKind.NO_INTERNET;
        } else if (webViewErrorCode == -8) {
            kind = com.mukuyujuniorschool.portal.sync
                    .ConnectivityStateMachine.FailureKind.TIMEOUT;
        } else {
            kind = com.mukuyujuniorschool.portal.sync
                    .ConnectivityStateMachine.FailureKind
                    .SERVER_UNREACHABLE;
        }
        String message = com.mukuyujuniorschool.portal.sync
                .ConnectivityStateMachine.userMessage(kind);
        if (!ONLINE_ONLY && isEnrolledReady()) {
            message += " Tap Open offline app to use the records on "
                    + "this phone.";
        }
        return message;
    }

    /**
     * Automatic online/offline switching: debounced connectivity +
     * API-health transitions (ConnectivityWatcher). Reconnect restores
     * the exact portal route the user was on (never home) and syncs
     * once through the existing worker/scheduler; going offline keeps
     * the current page on screen and says why, distinctly.
     */
    private void registerNetworkCallback() {
        if (connectivityWatcher == null) {
            connectivityWatcher =
                    new com.mukuyujuniorschool.portal.sync
                            .ConnectivityWatcher(this,
                                    this::onLinkTransition);
        }
        connectivityWatcher.start();
    }

    private void unregisterNetworkCallback() {
        if (connectivityWatcher != null) connectivityWatcher.stop();
    }

    private void onLinkTransition(
            com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine
                    .Transition transition) {
        refreshConnectionStatus();
        boolean online = transition.to
                == com.mukuyujuniorschool.portal.sync
                        .ConnectivityStateMachine.LinkState.ONLINE;
        if (online) {
            if (transition.syncNow()) {
                if (!ONLINE_ONLY) OfflineSyncWorker.schedule(this);
                if (!ONLINE_ONLY && com.mukuyujuniorschool.portal.sync.NativeSyncFlags
                        .fromContext(this).engineEnabled()) {
                    com.mukuyujuniorschool.portal.sync.SyncScheduler
                            .scheduleSyncSoon(this);
                }
                if (!ONLINE_ONLY) maybeAutoRefreshSnapshot();
            }
            if (offlinePanel != null
                    && offlinePanel.getVisibility() == View.VISIBLE
                    && portalWebView != null
                    && !reconnectRestoreFailed) {
                // Restore the queued deep link / requested route /
                // current-or-last page on its own host, not home on
                // the primary host.
                String restore = pendingDeepLinkUrl != null
                        ? pendingDeepLinkUrl
                        : PortalRoutePolicy.retryUrl(
                                portalWebView.getUrl(),
                                lastTrustedPortalUrl, requestedPortalRoute,
                                persistedPortalHost());
                portalMainFrameRetried = false;
                nativeOfflineRouteOpened = false;
                reconnectRestorePending = true;
                offlinePanel.setVisibility(View.GONE);
                portalWebView.setVisibility(View.VISIBLE);
                portalWebView.loadUrl(restore);
            }
        } else {
            // Keep the current page/route visible; only report the
            // distinct cause. A failed navigation still routes to the
            // native offline app via handlePortalLoadFailure.
            Toast.makeText(this,
                    com.mukuyujuniorschool.portal.sync
                            .ConnectivityStateMachine.userMessage(
                                    transition.failure),
                    Toast.LENGTH_LONG).show();
        }
    }

    private volatile int connectionStatusGeneration;
    private void refreshConnectionStatus() {
        if (connectionStatus == null) return;
        // ANR: onStart/onLinkTransition/panel paths each queued a
        // statusLine (envelope validate) on the single startup
        // executor. Coalesce bursts; visible text still updates.
        long nowMs = SystemClock.uptimeMillis();
        boolean statusDue = nowMs - lastConnectionStatusCheckAt >= 5000L;
        if (statusDue) lastConnectionStatusCheckAt = nowMs;
        boolean online = OfflineReadiness.isNetworkAvailable(this);
        // ANR fix: statusLine decrypts/validates the workspace; never
        // on the main thread. Show online/offline immediately, fill
        // the readiness description when the background check returns.
        final int generation = ++connectionStatusGeneration;
        if (!ONLINE_ONLY && statusDue && !startupExecutor.isShutdown()) {
            startupExecutor.execute(() -> {
                String readiness;
                try {
                    readiness = OfflineReadiness.statusLine(storeOrCreate(), online);
                } catch (Exception exception) {
                    readiness = online ? "Online" : "Offline";
                }
                final String readinessResult = readiness;
                runOnUiThread(() -> {
                    if (generation != connectionStatusGeneration || isFinishing() || isDestroyed()) return;
                    connectionStatus.setContentDescription(readinessResult);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) connectionStatus.setTooltipText(readinessResult);
                    if (!online && offlineMessage != null
                            && offlinePanel != null && offlinePanel.getVisibility() == View.VISIBLE) {
                        offlineMessage.setText(readinessResult);
                    }
                });
            });
        }
        String readiness = online ? "Online" : "Offline";
        // Visible display-mode indicator: desktop is the default and
        // the mode Ian asked for; phone view can never hide silently.
        connectionStatus.setText((online ? "● Online" : "● Offline")
            + (isDesktopMode() ? " · Desktop" : " · Phone"));
        connectionStatus.setTextColor(getColorCompat(online ? R.color.connection_online : R.color.connection_offline));
        connectionStatus.setContentDescription(readiness);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) connectionStatus.setTooltipText(readiness);
        if (!online && offlineMessage != null) offlineMessage.setText(readiness);
    }

    /** Fresh online bottom bar: Back/Home/Refresh/Updates/Downloads. */
    private void setupOnlineBottomBar() {
        View bar = findViewById(R.id.bottom_bar);
        if (bar == null) return;
        bar.setVisibility(View.VISIBLE);
        findViewById(R.id.bottom_back).setOnClickListener(v -> {
            if (portalWebView != null && portalWebView.canGoBack()) {
                portalWebView.goBack();
            }
        });
        findViewById(R.id.bottom_home).setOnClickListener(v -> {
            if (offlinePanel != null) offlinePanel.setVisibility(View.GONE);
            if (portalWebView != null) portalWebView.loadUrl(PORTAL_URL);
        });
        findViewById(R.id.bottom_refresh).setOnClickListener(v -> retryPortal());
        findViewById(R.id.bottom_updates).setOnClickListener(v ->
            startActivity(new Intent(this, UpdatesActivity.class)));
        findViewById(R.id.bottom_downloads).setOnClickListener(v ->
            startActivity(new Intent(this, DownloadsActivity.class)));
    }

    private void showConnectionDetails() {
        boolean online = OfflineReadiness.isNetworkAvailable(this);
        if (ONLINE_ONLY) {
            showConnectionDetailsDialog(online, online
                    ? "Online — live school portal"
                    : "No internet — app works purely online; saved "
                            + "downloads remain on this phone");
            return;
        }
        if (!startupExecutor.isShutdown()) {
            startupExecutor.execute(() -> {
                String readiness;
                try {
                    readiness = OfflineReadiness.statusLine(storeOrCreate(), online);
                } catch (Exception exception) {
                    readiness = online ? "Online" : "Offline";
                }
                final String readinessResult = readiness;
                runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) showConnectionDetailsDialog(online, readinessResult); });
            });
            return;
        }
        showConnectionDetailsDialog(online, online ? "Online" : "Offline");
    }
    private void showConnectionDetailsDialog(boolean online, String readiness) {
        String message = readiness
            + "\n\nThe normal desktop school portal remains the only workspace. "
            + (ONLINE_ONLY
                ? "Downloads you save stay in Downloads/Mukuyu on this phone."
                : (online
                    ? "Pending local changes will synchronize automatically while this phone is enrolled."
                    : "Saved portal data and queued changes remain on this phone until connectivity returns."));
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(ONLINE_ONLY ? "Connection" : "Connection and offline readiness")
            .setMessage(message)
            .setPositiveButton("Close", null);
        if (!ONLINE_ONLY) {
            builder.setNeutralButton("Sync now",
                    (dialog, which) -> beginOfflineSync());
        } else {
            builder.setNeutralButton("Downloads", (dialog, which) ->
                    startActivity(new Intent(this, DownloadsActivity.class)));
        }
        builder.show();
    }

    private void maybeAutoRefreshSnapshot() {
        if (ONLINE_ONLY) return;
        if (syncInProgress || !isNetworkAvailable()
                || startupExecutor.isShutdown()) return;
        // ANR fix: workspace decrypt/parse off the main thread.
        startupExecutor.execute(this::maybeAutoRefreshSnapshotBlocking);
    }
    private void maybeAutoRefreshSnapshotBlocking() {
        if (syncInProgress || !isNetworkAvailable()) return;
        try { storeOrCreate(); } catch (Exception exception) { return; }
        long now = System.currentTimeMillis();
        if (now - lastAutoSnapshotCheckAt < AUTO_REFRESH_CHECK_COOLDOWN_MS) return;
        lastAutoSnapshotCheckAt = now;
        try {
            String actorId = offlineCacheStore.getAuthorizedActorId();
            if (actorId == null || actorId.isEmpty()) return;
            String token = offlineCacheStore.getTokenForActor(actorId);
            if (token == null || token.isEmpty()) return;
            String savedAt = offlineCacheStore.getSavedAtForActor(actorId);
            boolean stale = savedAt == null || savedAt.trim().isEmpty();
            if (!stale) {
                SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date downloadedAt = format.parse(savedAt);
                stale = downloadedAt == null || now - downloadedAt.getTime() >= SNAPSHOT_AUTO_REFRESH_MS;
            }
            boolean hasQueuedEdits = offlineCacheStore.pendingOperationCount() > 0;
            if (hasQueuedEdits || stale) performOfflineSync(null, true);
        } catch (Exception ignored) { }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void goBack() {
        if (customView != null) {
            hideCustomView();
            return;
        }
        if (fullscreen) {
            setFullscreen(false);
            return;
        }
        WebView current = popupWebView != null ? popupWebView : portalWebView;
        if (current != null && current.canGoBack()) current.goBack();
        else if (popupWebView != null) closeLoginPopup();
        else if (current != null && !PortalOriginPolicy.portalHomeUrlFor(current.getUrl())
                .equals(current.getUrl())) loadPortalHome();
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            hideCustomView();
            return;
        }
        if (fullscreen) {
            setFullscreen(false);
            return;
        }
        WebView current = popupWebView != null ? popupWebView : portalWebView;
        if (current != null && current.canGoBack()) {
            current.goBack();
            return;
        }
        if (popupWebView != null) {
            closeLoginPopup();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle("Close school portal?")
            .setMessage("You can return to the portal any time from the app icon.")
            .setNegativeButton("Stay", (dialog, which) -> dialog.dismiss())
            .setPositiveButton("Close", (dialog, which) -> finish())
            .show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityForeground = true;
        registerNetworkCallback();
        refreshConnectionStatus();
        schedulePeriodicSyncIfEnrolled();
        // ANR: do not fire worker + snapshot sync + status + update
        // check concurrently with first WebView paint. Stagger
        // non-essential work; queued edits still sync via worker.
        updateHandler.removeCallbacks(deferredStartupWork);
        updateHandler.postDelayed(deferredStartupWork, 20000L);
        updateHandler.removeCallbacks(periodicUpdateCheck);
        // Let Android 6 complete the first WebView frame before starting network work.
        // The delayed check still runs on every foreground launch and repeats periodically.
        updateHandler.postDelayed(periodicUpdateCheck, 30_000L);
    }

    @Override
    protected void onStop() {
        activityForeground = false;
        unregisterNetworkCallback();
        updateHandler.removeCallbacks(deferredStartupWork);
        updateHandler.removeCallbacks(periodicUpdateCheck);
        // No deferred setup launch while stopped (setup/file
        // picker/background). Pending account is kept; onResume
        // resets idle and reschedules it.
        updateHandler.removeCallbacks(deferredAutoInitSetup);
        super.onStop();
    }

    private void schedulePeriodicSyncIfEnrolled() {
        if (ONLINE_ONLY) return;
        if (periodicSyncScheduledThisProcess) return;
        periodicSyncScheduledThisProcess = true;
        if (startupExecutor.isShutdown()) return;
        // ANR fix: workspace decrypt off the main thread (onStart).
        startupExecutor.execute(this::schedulePeriodicSyncIfEnrolledBlocking);
    }
    private void schedulePeriodicSyncIfEnrolledBlocking() {
        try { storeOrCreate(); } catch (Exception exception) { return; }
        try {
            String actorId = offlineCacheStore.getAuthorizedActorId();
            if (actorId == null || actorId.isEmpty()) { periodicSyncScheduledThisProcess = false; return; }
            String token = offlineCacheStore.getTokenForActor(actorId);
            if (token == null || token.isEmpty()) { periodicSyncScheduledThisProcess = false; return; }
            if (!ONLINE_ONLY) OfflineSyncWorker.schedulePeriodic(this);
        } catch (Exception exception) {
            android.util.Log.w("MukuyuOffline", "Periodic refresh could not be scheduled for the cached account ("
                + exception.getClass().getSimpleName() + ").");
        }
    }

    @Override public boolean dispatchTouchEvent(
            android.view.MotionEvent event) {
        noteUserInteraction();
        return super.dispatchTouchEvent(event);
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        noteUserInteraction();
    }

    @Override public boolean dispatchGenericMotionEvent(
            android.view.MotionEvent event) {
        noteUserInteraction();
        return super.dispatchGenericMotionEvent(event);
    }

    @Override protected void onResume() {
        super.onResume();
        activityForeground = true;
        // Returning to the portal restarts the idle stretch: time
        // spent in setup/file picker/background never counts
        // toward opening setup, and a pending deferral removed
        // in onStop is rescheduled from now.
        noteUserInteraction();
        if (pendingAutoInitAccountId != null) {
            scheduleDeferredAutoInitSetup();
        }
        // Refit after returning (setup/file picker/keyboard may
        // have changed container height while paused; a stale
        // half-height geometry left cream below the page).
        if (desktopLayoutForced && portalWebView != null) {
            portalWebView.post(() -> {
                if (desktopLayoutForced && portalWebView != null) {
                    applyForcedDesktopGeometry(portalWebView);
                }
            });
        }
        if (portalWebView != null) portalWebView.onResume();
        if (popupWebView != null) popupWebView.onResume();
    }
    @Override protected void onPause() {
        activityForeground = false;
        long cookieFlushStarted = android.os.SystemClock.elapsedRealtime();
        CookieManager.getInstance().flush();
        long cookieFlushMs = android.os.SystemClock.elapsedRealtime() - cookieFlushStarted;
        if (cookieFlushMs > 50) {
            android.util.Log.w("MukuyuPortal", "Cookie flush took " + cookieFlushMs + "ms");
        }
        if (portalWebView != null) portalWebView.onPause();
        if (popupWebView != null) popupWebView.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (portalWebView != null) portalWebView.saveState(outState);
        outState.putString(STATE_REQUESTED_ROUTE, requestedPortalRoute);
        outState.putString(STATE_LAST_TRUSTED_URL, lastTrustedPortalUrl);
        outState.putString(STATE_PENDING_DEEP_LINK, pendingDeepLinkUrl);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onConfigurationChanged(
            android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation is handled in place (manifest configChanges): the
        // WebView/page survive, the desktop canvas refits to the new
        // width and system-bar insets are re-applied.
        if (appRoot != null) appRoot.requestApplyInsets();
        // Posted, not immediate: at this point the views still have
        // their pre-rotation width, so an immediate refit would pin
        // the old initial-scale. postDesktopRefit runs after layout
        // with the new width (the layout listener is the backstop
        // for width changes without a config change, e.g.
        // split-screen).
        postDesktopRefit(portalWebView);
        postDesktopRefit(popupWebView);
        // New width/orientation/density: previous innerWidth proof
        // (and its throttle) no longer applies. Re-verify the live
        // page; recovery stages stay bounded as before.
        resetDesktopVerification();
        if (portalWebView != null && mainFrameLoadingUrl == null) {
            verifyDesktopInnerWidth(portalWebView,
                    portalWebView.getUrl());
        }
    }

    @Override
    protected void onDestroy() {
        clearBlankPageWatchdog();
        downloadBridgeCapability = null;
        portalDocumentGeneration++;
        updateHandler.removeCallbacksAndMessages(null);
        syncExecutor.shutdownNow();
        startupExecutor.shutdownNow();
        downloadExecutor.shutdownNow();
        synchronized (blobTransferLock) {
            clearActiveBlobTransferLocked(true);
            pendingInlineBlobUrl = null;
            pendingInlineBlobId = null;
            inlineBlobFetchId = null;
            dataDownloadPreparing = false;
        }
        clearPendingGeneratedFile(true);
        if (syncProgressDialog != null) {
            syncProgressDialog.dismiss();
            syncProgressDialog = null;
        }
        closeLoginPopup();
        if (downloadReceiver != null) {
            try { unregisterReceiver(downloadReceiver); } catch (Exception ignored) { }
        }
        if (filePathCallback != null) {
            filePathCallback.onReceiveValue(null);
            filePathCallback = null;
        }
        if (portalWebView != null) {
            removeDesktopDocumentStartScript(portalWebView);
            desktopRefitWidthDp.remove(portalWebView);
            portalWebView.stopLoading();
            portalWebView.removeJavascriptInterface("MukuyuDownloads");
            portalWebView.setWebChromeClient(null);
            portalWebView.setWebViewClient(null);
            portalWebView.destroy();
        }
        if (!syncInProgress && offlineCacheStore != null) offlineCacheStore.close();
        super.onDestroy();
    }
}
