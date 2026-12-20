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
import android.graphics.Insets;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.os.SystemClock;
import android.view.Gravity;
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
import android.webkit.WebViewClient;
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

public class MainActivity extends Activity {
    private static final String PORTAL_URL = "https://mukuyujs.vercel.app/";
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
    private static final String DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 MukuyuAndroidNative/1";
    private static final String INSTALLATION_PREFS = "mukuyu_android_installation";
    private static final String INSTALLATION_ID_KEY = "installation_id";

    private volatile WebView portalWebView;
    private volatile String portalBridgePageUrl;
    private WebView popupWebView;
    private FrameLayout popupShell;
    private FrameLayout webContainer;
    private View appRoot;
    private View topBar;
    private View bottomBar;
    private View offlinePanel;
    private View loadingOverlay;
    private TextView offlineMessage;
    private TextView connectionStatus;
    private ProgressBar loadingProgress;
    private OfflineCacheStore offlineCacheStore;
    private String offlineDatabaseError;
    private final ExecutorService syncExecutor = Executors.newSingleThreadExecutor();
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
    private boolean networkCallbackRegistered;
    private boolean offlineFallbackOpened;
    /** One automatic retry per portal load failure (PortalFallbackPolicy). */
    private boolean portalMainFrameRetried;
    private boolean nativeOfflineRouteOpened;
    private Button offlinePanelButton;
    private long lastPdfDownloadId = -1L;
    private ConnectivityManager.NetworkCallback networkCallback;
    private BroadcastReceiver downloadReceiver;
    private String pendingDownloadUrl;
    private String pendingDownloadUserAgent;
    private String pendingDownloadDisposition;
    private String pendingDownloadMimeType;
    private long lastAutoSnapshotCheckAt;
    private volatile String workspaceCacheNonce;
    private volatile long workspaceCacheNonceGeneration;
    private volatile long workspaceCacheNonceDocumentGeneration = -1L;
    private volatile String offlineEnrollmentFailureMessage;
    private volatile String downloadBridgeCapability;
    private UpdateManager updateManager;
    private final android.os.Handler updateHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable periodicUpdateCheck = new Runnable() {
        @Override public void run() {
            if (isNetworkAvailable()) {
                if (updateManager == null) updateManager = new UpdateManager(MainActivity.this);
                updateManager.checkForUpdates(true, result -> { });
            }
            updateHandler.postDelayed(this, 6L * 60L * 60L * 1000L);
        }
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
        // READY enrolment + no validated network: open the native
        // offline app (PIN unlock in OfflineSetupActivity), never a
        // WebView that can only fail without data bundles. This is
        // the cold-start/force-stop/reboot path.
        if (isEnrolledReady() && !isNetworkAvailable()
                && !(getIntent() != null && getIntent()
                        .getBooleanExtra("force_desktop_portal", false))) {
            startActivity(new Intent(this,
                    com.mukuyujuniorschool.portal.provisioning
                            .OfflineSetupActivity.class));
            finish();
            return;
        }
        if (shouldOpenNativePortal()) {
            if (isOfflineDeviceUnlockRequired()) {
                requestOfflineDeviceUnlock();
                return;
            }
            Intent nativePortal = new Intent(this, NativePortalActivity.class);
            String workspaceJson = getIntent() == null ? null : getIntent().getStringExtra(NativeSessionStore.EXTRA_WORKSPACE_JSON);
            if (workspaceJson != null) nativePortal.putExtra(NativeSessionStore.EXTRA_WORKSPACE_JSON, workspaceJson);
            startActivity(nativePortal);
            finish();
            return;
        }
        getWindow().setStatusBarColor(getColorCompat(R.color.school_navy));
        getWindow().setNavigationBarColor(getColorCompat(R.color.school_navy));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setContentView(R.layout.activity_main);

        appRoot = findViewById(R.id.app_root);
        webContainer = findViewById(R.id.web_container);
        portalWebView = findViewById(R.id.portal_webview);
        topBar = findViewById(R.id.top_bar);
        bottomBar = findViewById(R.id.bottom_bar);
        offlinePanel = findViewById(R.id.offline_panel);
        loadingOverlay = findViewById(R.id.loading_overlay);
        offlineMessage = findViewById(R.id.offline_message);
        connectionStatus = findViewById(R.id.connection_status);
        loadingProgress = findViewById(R.id.loading_progress);
        offlineDatabaseError = getIntent() == null ? null : getIntent().getStringExtra("offline_database_error");
        try {
            offlineCacheStore = new OfflineCacheStore(this);
            offlineDatabaseError = null;
        } catch (Exception exception) {
            offlineDatabaseError = "The local database could not be opened. Existing local data was not erased.";
        }

        configureSystemBars();
        requestNotificationPermissionSafely();
        configureWebView(portalWebView, true);
        setupDownloadReceiver();

        findViewById(R.id.fullscreen_button).setOnClickListener(v -> setFullscreen(!fullscreen));
        findViewById(R.id.back_button).setOnClickListener(v -> goBack());
        findViewById(R.id.home_button).setOnClickListener(v -> loadPortalHome());
        findViewById(R.id.reload_button).setOnClickListener(v -> retryPortal());
        findViewById(R.id.updates_button).setOnClickListener(v -> openUpdatePage());
        findViewById(R.id.downloads_button).setOnClickListener(v -> openDownloads());
        findViewById(R.id.sync_button).setOnClickListener(v -> beginOfflineSync());
        findViewById(R.id.offline_setup_button).setOnClickListener(v -> openOfflineSetup());
        findViewById(R.id.retry_button).setOnClickListener(v -> retryPortal());
        offlinePanelButton = findViewById(R.id.offline_panel_button);
        offlinePanelButton.setOnClickListener(v -> {
            // Explicit tap always works, even after an automatic route.
            nativeOfflineRouteOpened = false;
            offlineFallbackOpened = false;
            openNativeOfflineOrSetup();
        });
        connectionStatus.setOnClickListener(v -> showConnectionDetails());

        // Already-enrolled devices (flags enabled only after a verified
        // READY first sync) keep background sync scheduled across
        // restarts/updates. No-op while not enrolled.
        if (com.mukuyujuniorschool.portal.sync.NativeSyncFlags.fromContext(this)
                .engineEnabled()) {
            com.mukuyujuniorschool.portal.sync.SyncScheduler.schedulePeriodic(this);
        }

        String urlToLoad = OfflineSupport.decidePortalUrl(this, offlineCacheStore, PORTAL_URL);
        if (urlToLoad == null) {
            if (OfflineSupport.hasUsableOfflineData(offlineCacheStore)) {
                openOfflineFallback();
            } else {
                showOfflineError(PortalFallbackPolicy.unreachableMessage(
                        isNetworkAvailable(), isEnrolledReady()));
            }
        } else if (savedInstanceState != null) {
            if (portalWebView.restoreState(savedInstanceState) == null) portalWebView.loadUrl(urlToLoad);
        } else {
            portalWebView.loadUrl(urlToLoad);
        }
    }

    private boolean isOfflineDeviceUnlockRequired() {
        if (OfflineReadiness.isNetworkAvailable(this)) return false;
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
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

    /** Native parity is selected explicitly online and automatically for a cached offline workspace. */
    private boolean shouldOpenNativePortal() {
        Intent intent = getIntent();
        if (intent != null && intent.getBooleanExtra("force_desktop_portal", false)) return false;
        if (intent != null && intent.getBooleanExtra("use_native_portal", false)) return true;
        // A fully validated, account-bound workspace is the offline application
        // surface. Do not send an offline user into a WebView that can only show
        // a stale network cache, and do not route malformed partial data into a
        // native screen that cannot render it.
        if (OfflineReadiness.isNetworkAvailable(this)) return false;
        try {
            OfflineCacheStore store = new OfflineCacheStore(getApplicationContext());
            boolean hasWorkspace = OfflineReadiness.hasUsableSnapshot(store);
            store.close();
            return hasWorkspace;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    private int getColorCompat(int colorId) {
        return getResources().getColor(colorId);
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = safe.left;
                top = safe.top;
                right = safe.right;
                bottom = safe.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, fullscreen ? 0 : top, right, fullscreen ? 0 : bottom);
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
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);
        // Always render the real desktop portal. Native zoom remains available so
        // the wide desktop canvas can be read without switching to a mobile UI.
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUserAgentString(DESKTOP_USER_AGENT);
        settings.setTextZoom(100);
        view.setBackgroundColor(0xFFFFFFFF);
        view.setWebViewClient(new PortalWebViewClient());
        view.setWebChromeClient(createChromeClient(mainWindow));
        if (mainWindow) {
            view.addJavascriptInterface(new BlobDownloadBridge(), "MukuyuDownloads");
            view.setDownloadListener(createDownloadListener());
        }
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
                loadingProgress.setVisibility(progress < 100 ? View.VISIBLE : View.GONE);
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (!mainWindow) return false;
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                Intent intent;
                try {
                    intent = params.createIntent();
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                    startActivityForResult(intent, REQUEST_PICK_FILES);
                } catch (Exception exception) {
                    ValueCallback<Uri[]> failedCallback = filePathCallback;
                    filePathCallback = null;
                    if (failedCallback != null) failedCallback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this, "No file picker is available on this device.", Toast.LENGTH_LONG).show();
                    return true;
                }
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                if (!mainWindow || popupWebView != null || !isUserGesture) return false;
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
        };
    }

    private WebView createLoginPopup() {
        popupShell = new FrameLayout(this);
        popupShell.setBackgroundColor(0xFFFFFFFF);
        popupShell.setElevation(12f);
        LinearLayout popupColumn = new LinearLayout(this);
        popupColumn.setOrientation(LinearLayout.VERTICAL);
        popupColumn.setBackgroundColor(0xFFFFFFFF);
        LinearLayout popupHeader = new LinearLayout(this);
        popupHeader.setGravity(Gravity.CENTER_VERTICAL);
        popupHeader.setPadding(dp(12), 0, dp(8), 0);
        popupHeader.setBackgroundColor(getColorCompat(R.color.school_navy));
        TextView title = new TextView(this);
        title.setText("Secure sign-in / new page");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(14f);
        title.setTypeface(null, 1);
        popupHeader.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1f));
        Button close = new Button(this);
        close.setText("Close");
        close.setAllCaps(false);
        popupHeader.addView(close, new LinearLayout.LayoutParams(dp(76), dp(44)));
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
        if (popupWebView != null) {
            popupWebView.stopLoading();
            popupWebView.loadUrl("about:blank");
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
            if (isTrustedUrl(uri.toString())
                    || (view == popupWebView && PortalOriginPolicy.isTrustedPopupAuthUrl(uri.toString()))) return false;
            if ("mailto".equals(scheme) || "tel".equals(scheme) || "sms".equals(scheme)) {
                openExternal(uri);
                return true;
            }
            if ("http".equals(scheme)) {
                Toast.makeText(MainActivity.this, "An insecure HTTP link was blocked. Only HTTPS links are allowed.", Toast.LENGTH_LONG).show();
                return true;
            }
            if ("https".equals(scheme)) {
                openExternal(uri);
                return true;
            }
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            if (view == portalWebView) {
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
                loadingOverlay.setVisibility(View.VISIBLE);
                offlinePanel.setVisibility(View.GONE);
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view == portalWebView && isTrustedUrl(url) && isTrustedUrl(view.getUrl())) {
                portalMainFrameRetried = false;
                nativeOfflineRouteOpened = false;
                portalWebView.setVisibility(View.VISIBLE);
                if (downloadBridgeCapability == null) downloadBridgeCapability = UUID.randomUUID().toString();
                loadingProgress.setVisibility(View.GONE);
                loadingOverlay.setVisibility(View.GONE);
                offlinePanel.setVisibility(View.GONE);
                applyResponsiveViewport(view);
                injectNativeAndroidPresentation(view);
                injectBlobDownloadHook(view);
                injectWorkspaceCacheBridge(view);
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (view == portalWebView && request.isForMainFrame()) {
                handlePortalLoadFailure(
                        PortalFallbackPolicy.unreachableMessage(
                                isNetworkAvailable(), isEnrolledReady()),
                        request.getUrl() == null ? null
                                : request.getUrl().toString(),
                        true);
            }
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse response) {
            if (view == portalWebView && request.isForMainFrame() && response.getStatusCode() >= 400) {
                handlePortalLoadFailure(
                        PortalFallbackPolicy.httpErrorMessage(
                                response.getStatusCode(), isNetworkAvailable(),
                                isEnrolledReady()),
                        request.getUrl() == null ? null
                                : request.getUrl().toString(),
                        true);
            }
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            if (view == portalWebView) {
                // Never auto-retry an unverified connection.
                handlePortalLoadFailure(
                        PortalFallbackPolicy.sslErrorMessage(isEnrolledReady()),
                        null, false);
            }
        }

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

    private void openExternal(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            startActivity(intent);
        } catch (Exception exception) {
            Toast.makeText(this, "No app can open that link.", Toast.LENGTH_LONG).show();
        }
    }

    private DownloadListener createDownloadListener() {
        return (url, userAgent, contentDisposition, mimeType, contentLength) -> {
            DownloadUrlPolicy.Kind kind = DownloadUrlPolicy.classify(url);
            if (kind == DownloadUrlPolicy.Kind.HTTPS) {
                enqueueDownload(url, userAgent, contentDisposition, mimeType);
            } else if (kind == DownloadUrlPolicy.Kind.BLOB) {
                String source = url.substring("blob:".length());
                if (portalWebView == null || !isTrustedUrl(portalWebView.getUrl()) || !isTrustedUrl(source)) {
                    showUnsupportedDownload();
                    return;
                }
                queueBlobDownload(url, guessGeneratedFilename(url, contentDisposition, mimeType), mimeType);
            } else if (kind == DownloadUrlPolicy.Kind.DATA) {
                if (portalWebView == null || !isTrustedUrl(portalWebView.getUrl())) {
                    showUnsupportedDownload();
                    return;
                }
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
        String guessed = URLUtil.guessFileName(url, contentDisposition, mimeType);
        if (guessed == null || guessed.trim().isEmpty() || guessed.equalsIgnoreCase("download")) guessed = "Mukuyu-download";
        String safe = sanitizeFilename(guessed);
        if (!safe.contains(".")) {
            String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(normalizeMimeType(mimeType));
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
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(normalizeMimeType(candidateMime));
        return sanitizeFilename("Mukuyu-download" + (extension == null || extension.trim().isEmpty() ? "" : "." + extension));
    }

    private String normalizeMimeType(String raw) {
        if (raw == null) return "application/octet-stream";
        String value = raw.trim();
        int parameter = value.indexOf(';');
        if (parameter >= 0) value = value.substring(0, parameter).trim();
        return value.matches("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")
            ? value : "application/octet-stream";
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
            pendingBlobMime = normalizeMimeType(mimeType);
            pendingBlobName = sanitizeFilename(fileName);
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
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            fileName = sanitizeFilename(fileName);
            fileName = uniqueDownloadFilename(fileName);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setTitle(fileName);
            request.setDescription("Downloading from Mukuyu Junior School");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(false);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Mukuyu Junior School/" + fileName);
            if (mimeType != null && !mimeType.trim().isEmpty()) request.setMimeType(mimeType);
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) request.addRequestHeader("Cookie", cookie);
            if (userAgent != null && !userAgent.isEmpty()) request.addRequestHeader("User-Agent", userAgent);
            request.addRequestHeader("Referer", PORTAL_URL);
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            long id = manager.enqueue(request);
            boolean isPdf = (mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("pdf")) || fileName.toLowerCase(Locale.ROOT).endsWith(".pdf");
            lastPdfDownloadId = isPdf ? id : -1L;
            Toast.makeText(this, "Download started. It will appear in Downloads / Mukuyu Junior School.", Toast.LENGTH_LONG).show();
        } catch (Exception exception) {
            Toast.makeText(this, "The download could not be started. Please retry.", Toast.LENGTH_LONG).show();
        }
    }

    private String uniqueDownloadFilename(String fileName) {
        String base = fileName == null || fileName.trim().isEmpty() ? "Mukuyu-download" : fileName;
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        int dot = base.lastIndexOf('.');
        if (dot > 0 && dot < base.length() - 1) {
            return base.substring(0, dot) + "-" + stamp + base.substring(dot);
        }
        return base + "-" + stamp;
    }

    private void openDownloads() {
        startActivity(new Intent(this, DownloadsActivity.class));
    }

    private void setupDownloadReceiver() {
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id == lastPdfDownloadId) {
                    lastPdfDownloadId = -1L;
                    if (!isDownloadSuccessful(id)) {
                        Toast.makeText(MainActivity.this, "The PDF download failed. Check your connection or available storage, then try again.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    openDownloadedDocument(id, true);
                }
            }
        };
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(downloadReceiver, filter);
    }

    private void openDownloadedDocument(long id, boolean openAsPdf) {
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        Uri uri = manager.getUriForDownloadedFile(id);
        if (uri == null) {
            Toast.makeText(this, "The document was downloaded but could not be opened.", Toast.LENGTH_LONG).show();
            return;
        }
        String mime = manager.getMimeTypeForDownloadedFile(id);
        if (openAsPdf || (mime != null && mime.toLowerCase(Locale.ROOT).contains("pdf"))) {
            openPdfViewer(uri);
        } else {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime == null ? "application/octet-stream" : mime);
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

    private void applyResponsiveViewport(WebView view) {
        if (view == null) return;
        String script = "(function(){var m=document.querySelector('meta[name=\"viewport\"]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.content='width=1024, initial-scale=1, minimum-scale=0.25, maximum-scale=5, user-scalable=yes';window.dispatchEvent(new Event('resize'));})();";
        view.evaluateJavascript(script, null);
    }

    /** Applies only inside the native app; normal browser/PWA behavior is unchanged. */
    private void injectNativeAndroidPresentation(WebView view) {
        if (view == null) return;
        String script = "(function(){"
            + "window.__MUKUYU_NATIVE_ANDROID=true;"
            + "window.addEventListener('beforeinstallprompt',function(e){e.preventDefault();e.stopImmediatePropagation();},true);"
            + "var styleId='mukuyu-native-android-layout';var style=document.getElementById(styleId);"
            + "if(!style){style=document.createElement('style');style.id=styleId;style.textContent='"
            + "html{min-width:0!important;}"
            + "body{overflow-x:auto!important;}"
            + "[role=dialog],dialog,.modal,.modal-dialog,.drawer,[class*=modal],[class*=drawer],[class*=popover]{"
            + "box-sizing:border-box!important;max-width:calc(100vw - 24px)!important;max-height:calc(100dvh - 24px - env(safe-area-inset-top) - env(safe-area-inset-bottom))!important;overflow:auto!important;}"
            + "#offline-cache-panel{position:fixed!important;right:max(12px,env(safe-area-inset-right))!important;top:max(64px,calc(env(safe-area-inset-top) + 56px))!important;bottom:auto!important;max-width:calc(100vw - 24px)!important;max-height:calc(100dvh - 88px - env(safe-area-inset-bottom))!important;overflow-y:auto!important;overscroll-behavior:contain!important;}"
            + "[role=dialog] button,dialog button,.modal button,.drawer button{max-width:100%;}"
            + "';(document.head||document.documentElement).appendChild(style);}"
            + "function hideInstallPrompt(root){var nodes=(root||document).querySelectorAll?"
            + "(root||document).querySelectorAll('[id*=install i],[class*=install i],[id*=pwa i],[class*=pwa i],[aria-label*=install i]'):[];"
            + "for(var i=0;i<nodes.length;i++){var n=nodes[i],t=(n.innerText||n.textContent||'').toLowerCase();"
            + "if(/add chrome shortcut|add to home screen|install (this )?(app|pwa)|progressive web app|install mukuyu/.test(t)&&!/install(ed)? (school|report|data)/.test(t))n.style.setProperty('display','none','important');}}"
            + "hideInstallPrompt();if(window.MutationObserver)new MutationObserver(function(m){"
            + "for(var i=0;i<m.length;i++)for(var j=0;j<m[i].addedNodes.length;j++)"
            + "if(m[i].addedNodes[j].nodeType===1)hideInstallPrompt(m[i].addedNodes[j]);"
            + "}).observe(document.documentElement,{childList:true,subtree:true});})();";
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
                    activeBlobName = guessGeneratedFilename(fileName, null, mimeType);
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
            if (offlineCacheStore == null) return rejectEnrollment("encrypted store unavailable");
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
                OfflineSyncWorker.schedule(MainActivity.this);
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
                || actorId == null || actorId.trim().isEmpty() || offlineCacheStore == null) return false;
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
            if (offlineCacheStore == null) {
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
                    OfflineSyncWorker.schedule(MainActivity.this);
                } catch (RuntimeException exception) {
                    android.util.Log.w("MukuyuOffline", "Workspace was saved, but immediate sync scheduling failed ("
                        + exception.getClass().getSimpleName() + ").");
                }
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
                || offlineCacheStore == null || syncExecutor.isShutdown()) return false;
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
                || actorId == null || moduleKey == null || offlineCacheStore == null) return null;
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
        String cleaned = name == null ? "Mukuyu-download" : name.replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..")) cleaned = "Mukuyu-download";
        return cleaned.length() > 150 ? cleaned.substring(0, 150) : cleaned;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OFFLINE_DEVICE_UNLOCK) {
            if (resultCode == RESULT_OK) {
                Intent nativePortal = new Intent(this, NativePortalActivity.class);
                String workspaceJson = getIntent() == null ? null : getIntent().getStringExtra(NativeSessionStore.EXTRA_WORKSPACE_JSON);
                if (workspaceJson != null) nativePortal.putExtra(NativeSessionStore.EXTRA_WORKSPACE_JSON, workspaceJson);
                startActivity(nativePortal);
            }
            finish();
            return;
        }
        if (requestCode == REQUEST_PICK_FILES) {
            if (filePathCallback != null) {
                Uri[] results = resultCode == RESULT_OK && data != null ? WebChromeClient.FileChooserParams.parseResult(resultCode, data) : null;
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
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
                    if (savedMime != null && savedMime.toLowerCase(Locale.ROOT).contains("pdf")) openPdfViewer(target);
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

    private void setFullscreen(boolean enabled) {
        fullscreen = enabled;
        topBar.setVisibility(enabled ? View.GONE : View.VISIBLE);
        bottomBar.setVisibility(enabled ? View.GONE : View.VISIBLE);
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
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
        ImageButton button = findViewById(R.id.fullscreen_button);
        button.setContentDescription(enabled ? "Exit full screen" : "Enter full screen");
    }

    private void loadPortalHome() {
        closeLoginPopup();
        portalMainFrameRetried = false;
        nativeOfflineRouteOpened = false;
        String urlToLoad = OfflineSupport.decidePortalUrl(this, offlineCacheStore, PORTAL_URL);
        if (urlToLoad == null) {
            if (isEnrolledReady() || OfflineSupport.hasUsableOfflineData(offlineCacheStore)) openNativeOfflineOrSetup();
            else showOfflineError(PortalFallbackPolicy.unreachableMessage(
                    isNetworkAvailable(), false));
            return;
        }
        offlinePanel.setVisibility(View.GONE);
        portalWebView.setVisibility(View.VISIBLE);
        portalWebView.loadUrl(urlToLoad);
    }

    private void retryPortal() {
        portalMainFrameRetried = false;
        nativeOfflineRouteOpened = false;
        String urlToLoad = OfflineSupport.decidePortalUrl(this, offlineCacheStore, PORTAL_URL);
        if (urlToLoad == null) {
            if (isEnrolledReady() || OfflineSupport.hasUsableOfflineData(offlineCacheStore)) openNativeOfflineOrSetup();
            else showOfflineError(PortalFallbackPolicy.unreachableMessage(
                    isNetworkAvailable(), false));
            return;
        }
        portalWebView.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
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
        startActivity(new Intent(this,
            com.mukuyujuniorschool.portal.provisioning.OfflineSetupActivity.class));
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
        offlineFallbackOpened = true;
        if (offlineCacheStore == null || syncExecutor.isShutdown()) {
            showOfflineError(PortalFallbackPolicy.unreachableMessage(
                    isNetworkAvailable(), isEnrolledReady()));
            return;
        }
        syncExecutor.execute(() -> {
            boolean hasWorkspace = false;
            try { hasWorkspace = offlineCacheStore.getAuthorizedWorkspace() != null; }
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
        if (offlineCacheStore == null) {
            Toast.makeText(this, offlineDatabaseError == null
                ? "The local offline database is unavailable. No local records were deleted."
                : offlineDatabaseError, Toast.LENGTH_LONG).show();
            return;
        }
        if (!OfflineSupport.allowNetworkCall(this, offlineCacheStore, OfflineSupport.Feature.SYNC)) {
            Toast.makeText(this, OfflineSupport.offlineMessage(OfflineSupport.Feature.SYNC), Toast.LENGTH_LONG).show();
            retryPortal();
            return;
        }
        String token;
        try {
            token = offlineCacheStore.getToken();
        } catch (Exception exception) {
            Toast.makeText(this, "Secure phone storage could not be opened. No local records were deleted; contact the school administrator before clearing or reinstalling the app.", Toast.LENGTH_LONG).show();
            return;
        }
        if (token == null || token.isEmpty()) {
            Toast.makeText(this, "Sign in online once to enroll this phone automatically.", Toast.LENGTH_LONG).show();
            retryPortal();
        } else performOfflineSync(null);
    }

    private void performOfflineSync(String ignoredLegacyEnrollmentHint) {
        performOfflineSync(null, false);
    }

    private void performOfflineSync(String ignoredLegacyEnrollmentHint, boolean backgroundRefresh) {
        if (syncInProgress) return;
        if (offlineCacheStore == null) {
            if (!backgroundRefresh) Toast.makeText(this, offlineDatabaseError == null
                ? "The local offline database is unavailable. No local records were deleted."
                : offlineDatabaseError, Toast.LENGTH_LONG).show();
            return;
        }
        syncInProgress = true;
        if (!backgroundRefresh) {
            syncProgressDialog = ProgressDialog.show(this, "Syncing school data", "Checking pending mark edits and downloading the approved records securely…", true, false);
        }
        syncExecutor.execute(() -> {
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
                    OfflineSyncWorker.schedule(MainActivity.this);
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
        loadingProgress.setVisibility(View.GONE);
        loadingOverlay.setVisibility(View.GONE);
        offlineMessage.setText(message);
        if (offlinePanelButton != null) {
            offlinePanelButton.setText(isEnrolledReady()
                    ? "Open offline app" : "Offline setup");
        }
        offlinePanel.setVisibility(View.VISIBLE);
        portalWebView.setVisibility(View.GONE);
        refreshConnectionStatus();
    }

    /** True only after a verified READY first sync on this device. */
    private boolean isEnrolledReady() {
        try {
            com.mukuyujuniorschool.portal.provisioning.ProvisioningState state =
                    new com.mukuyujuniorschool.portal.provisioning
                            .ProvisioningState(this);
            return state.stage
                    == com.mukuyujuniorschool.portal.provisioning
                            .ProvisioningState.Stage.READY
                    && state.accountId != null;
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
                                         boolean retryAllowed) {
        if (isFinishing() || isDestroyed()) return;
        boolean enrolledReady = isEnrolledReady();
        PortalFallbackPolicy.Action action = PortalFallbackPolicy.decide(
                portalMainFrameRetried, isNetworkAvailable(), enrolledReady,
                OfflineSupport.hasUsableOfflineData(offlineCacheStore),
                retryAllowed);
        switch (action) {
            case RETRY_ONCE:
                portalMainFrameRetried = true;
                offlinePanel.setVisibility(View.GONE);
                portalWebView.setVisibility(View.VISIBLE);
                loadingOverlay.setVisibility(View.VISIBLE);
                portalWebView.loadUrl(isTrustedUrl(failedUrl)
                        ? failedUrl : PORTAL_URL);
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
        if (isFinishing() || isDestroyed() || nativeOfflineRouteOpened) return;
        com.mukuyujuniorschool.portal.provisioning.ProvisioningState state =
                new com.mukuyujuniorschool.portal.provisioning
                        .ProvisioningState(this);
        if (state.stage == com.mukuyujuniorschool.portal.provisioning
                        .ProvisioningState.Stage.READY
                && state.accountId != null) {
            nativeOfflineRouteOpened = true;
            if (com.mukuyujuniorschool.portal.shell.ShellFlags
                    .fromContext(this).shellEnabled()) {
                Intent shell = new Intent(this,
                        com.mukuyujuniorschool.portal.shell
                                .NativeShellActivity.class);
                shell.putExtra(com.mukuyujuniorschool.portal.shell
                        .NativeShellActivity.EXTRA_ACCOUNT_ID, state.accountId);
                if (state.role != null) {
                    shell.putExtra(com.mukuyujuniorschool.portal.shell
                            .NativeShellActivity.EXTRA_ROLE, state.role);
                }
                shell.putExtra(com.mukuyujuniorschool.portal.shell
                        .NativeShellActivity.EXTRA_ROUTE,
                        com.mukuyujuniorschool.portal.shell.ShellRoutes
                                .FIRST_SYNC);
                startActivity(shell);
            } else {
                openOfflineSetup();
            }
            return;
        }
        if (OfflineSupport.hasUsableOfflineData(offlineCacheStore)) {
            openOfflineFallback();
            return;
        }
        nativeOfflineRouteOpened = true;
        openOfflineSetup();
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (manager == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network network = manager.getActiveNetwork();
            if (network == null) return false;
            android.net.NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            return capabilities != null
                && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }
        android.net.NetworkInfo info = manager.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    private void registerNetworkCallback() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (manager == null || networkCallbackRegistered) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                runOnUiThread(() -> {
                    refreshConnectionStatus();
                    if (offlinePanel.getVisibility() == View.VISIBLE) retryPortal();
                    OfflineSyncWorker.schedule(MainActivity.this);
                    maybeAutoRefreshSnapshot();
                });
            }

            @Override
            public void onLost(Network network) {
                runOnUiThread(MainActivity.this::refreshConnectionStatus);
            }

            @Override
            public void onCapabilitiesChanged(Network network, android.net.NetworkCapabilities capabilities) {
                runOnUiThread(() -> {
                    refreshConnectionStatus();
                    if (isNetworkAvailable() && offlinePanel.getVisibility() == View.VISIBLE) retryPortal();
                    if (isNetworkAvailable()) OfflineSyncWorker.schedule(MainActivity.this);
                    maybeAutoRefreshSnapshot();
                });
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) manager.registerDefaultNetworkCallback(networkCallback);
            else manager.registerNetworkCallback(new NetworkRequest.Builder().addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), networkCallback);
            networkCallbackRegistered = true;
        } catch (Exception ignored) { }
    }

    private void unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return;
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        try { if (manager != null && networkCallback != null) manager.unregisterNetworkCallback(networkCallback); }
        catch (Exception ignored) { }
        networkCallbackRegistered = false;
    }

    private void refreshConnectionStatus() {
        if (connectionStatus == null) return;
        boolean online = OfflineReadiness.isNetworkAvailable(this);
        String readiness = OfflineReadiness.statusLine(offlineCacheStore, online);
        connectionStatus.setText(online ? "● Online" : "● Offline");
        connectionStatus.setTextColor(getColorCompat(online ? R.color.connection_online : R.color.connection_offline));
        connectionStatus.setContentDescription(readiness);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) connectionStatus.setTooltipText(readiness);
        if (!online && offlineMessage != null) offlineMessage.setText(readiness);
    }

    private void showConnectionDetails() {
        boolean online = OfflineReadiness.isNetworkAvailable(this);
        String readiness = OfflineReadiness.statusLine(offlineCacheStore, online);
        String message = readiness
            + "\n\nThe normal desktop school portal remains the only workspace. "
            + (online
                ? "Pending local changes will synchronize automatically while this phone is enrolled."
                : "Saved portal data and queued changes remain on this phone until connectivity returns.");
        new AlertDialog.Builder(this)
            .setTitle("Connection and offline readiness")
            .setMessage(message)
            .setPositiveButton("Close", null)
            .setNeutralButton("Sync now", (dialog, which) -> beginOfflineSync())
            .show();
    }

    private void maybeAutoRefreshSnapshot() {
        if (offlineCacheStore == null || syncInProgress || !isNetworkAvailable()) return;
        long now = System.currentTimeMillis();
        if (now - lastAutoSnapshotCheckAt < AUTO_REFRESH_CHECK_COOLDOWN_MS) return;
        lastAutoSnapshotCheckAt = now;
        try {
            String workspaceJson = offlineCacheStore.getAuthorizedWorkspace();
            if (workspaceJson == null) return;
            String actorId = new JSONObject(workspaceJson).optString("actorId", "");
            if (actorId.isEmpty()) return;
            String token = offlineCacheStore.getToken();
            if (token == null || token.isEmpty()) return;
            String savedAt = offlineCacheStore.getSavedAtForActor(actorId);
            boolean stale = savedAt == null || savedAt.trim().isEmpty();
            if (!stale) {
                SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date downloadedAt = format.parse(savedAt);
                stale = downloadedAt == null || now - downloadedAt.getTime() >= SNAPSHOT_AUTO_REFRESH_MS;
            }
            boolean hasQueuedEdits = offlineCacheStore.getSyncChanges().length() > 0;
            if (hasQueuedEdits || stale) performOfflineSync(null, true);
        } catch (Exception ignored) { }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void goBack() {
        if (fullscreen) {
            setFullscreen(false);
            return;
        }
        WebView current = popupWebView != null ? popupWebView : portalWebView;
        if (current != null && current.canGoBack()) current.goBack();
        else if (popupWebView != null) closeLoginPopup();
        else loadPortalHome();
    }

    @Override
    public void onBackPressed() {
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
        registerNetworkCallback();
        refreshConnectionStatus();
        schedulePeriodicSyncIfEnrolled();
        if (isNetworkAvailable()) OfflineSyncWorker.schedule(this);
        maybeAutoRefreshSnapshot();
        updateHandler.removeCallbacks(periodicUpdateCheck);
        // Let Android 6 complete the first WebView frame before starting network work.
        // The delayed check still runs on every foreground launch and repeats periodically.
        updateHandler.postDelayed(periodicUpdateCheck, 10_000L);
    }

    @Override
    protected void onStop() {
        unregisterNetworkCallback();
        updateHandler.removeCallbacks(periodicUpdateCheck);
        super.onStop();
    }

    private void schedulePeriodicSyncIfEnrolled() {
        if (offlineCacheStore == null) return;
        try {
            String workspaceJson = offlineCacheStore.getAuthorizedWorkspace();
            if (workspaceJson == null) return;
            String actorId = new JSONObject(workspaceJson).optString("actorId", "");
            if (actorId.isEmpty()) return;
            String token = offlineCacheStore.getTokenForActor(actorId);
            if (token == null || token.isEmpty()) return;
            OfflineSyncWorker.schedulePeriodic(this);
        } catch (Exception exception) {
            android.util.Log.w("MukuyuOffline", "Periodic refresh could not be scheduled for the cached account ("
                + exception.getClass().getSimpleName() + ").");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        portalWebView.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        downloadBridgeCapability = null;
        portalDocumentGeneration++;
        updateHandler.removeCallbacksAndMessages(null);
        syncExecutor.shutdownNow();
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
