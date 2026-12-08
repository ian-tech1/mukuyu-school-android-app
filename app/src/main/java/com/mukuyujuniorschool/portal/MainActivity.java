package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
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
    private static final int REQUEST_PICK_FILES = 4101;
    private static final int REQUEST_SAVE_FILE = 4102;
    private static final int REQUEST_STORAGE_PERMISSION = 4103;
    private static final int REQUEST_NOTIFICATIONS_PERMISSION = 4104;
    private static final int MAX_BLOB_BYTES = 30 * 1024 * 1024;
    private static final long SNAPSHOT_AUTO_REFRESH_MS = 30L * 60L * 1000L;
    private static final long AUTO_REFRESH_CHECK_COOLDOWN_MS = 60L * 1000L;
    private static final String DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 MukuyuAndroidNative/1";

    private WebView portalWebView;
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
    private boolean syncInProgress;
    private ProgressDialog syncProgressDialog;
    private ValueCallback<Uri[]> filePathCallback;
    private byte[] pendingBlobBytes;
    private String pendingBlobMime;
    private String pendingBlobName;
    private boolean fullscreen;
    private boolean networkCallbackRegistered;
    private boolean offlineFallbackOpened;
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
        if (shouldOpenNativePortal()) {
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
        findViewById(R.id.retry_button).setOnClickListener(v -> retryPortal());
        connectionStatus.setOnClickListener(v -> showConnectionDetails());

        if (!isNetworkAvailable()) {
            portalWebView.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
            showOfflineError("Offline: showing the same school portal from saved local data where available.");
            portalWebView.loadUrl(PORTAL_URL);
        } else if (savedInstanceState != null) {
            if (portalWebView.restoreState(savedInstanceState) == null) portalWebView.loadUrl(PORTAL_URL);
        } else {
            portalWebView.loadUrl(PORTAL_URL);
        }
        handlePairingLink(getIntent());
    }

    /** Native cutover remains opt-in until every tab has a parity-tested repository. */
    private boolean shouldOpenNativePortal() {
        Intent intent = getIntent();
        return intent != null
            && intent.getBooleanExtra("use_native_portal", false)
            && !intent.getBooleanExtra("force_desktop_portal", false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handlePairingLink(intent);
    }

    private void handlePairingLink(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return;
        String code = PairingCodeLink.extractCode(intent.getDataString());
        Intent consumedIntent = new Intent(intent);
        consumedIntent.setAction(Intent.ACTION_MAIN);
        consumedIntent.setData(null);
        setIntent(consumedIntent);
        if (code != null) promptForPairingCode(code);
        else Toast.makeText(this, "This pairing QR link is invalid or incomplete. Ask the Super Admin for a new code.", Toast.LENGTH_LONG).show();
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
                workspaceCacheNonce = null;
                offlineFallbackOpened = false;
                loadingProgress.setVisibility(View.VISIBLE);
                loadingOverlay.setVisibility(View.VISIBLE);
                offlinePanel.setVisibility(View.GONE);
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view == portalWebView && isTrustedUrl(url)) {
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
                showOfflineError("The school portal could not be reached. Opening the school records saved on this phone.");
                openOfflineFallback();
            }
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse response) {
            if (view == portalWebView && request.isForMainFrame() && response.getStatusCode() >= 400) {
                int status = response.getStatusCode();
                String message = status >= 500
                    ? "The school portal is temporarily unavailable. Please retry shortly."
                    : "The school portal returned an error (HTTP " + status + "). Check the address or your access, then retry.";
                showOfflineError(message);
                openOfflineFallback();
            }
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            if (view == portalWebView) {
                showOfflineError("A secure HTTPS connection could not be verified. The app stopped this connection and is opening saved school records.");
                openOfflineFallback();
            }
        }

    }

    private boolean isTrustedUrl(String value) {
        return PortalOriginPolicy.isTrustedPortalUrl(value);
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
            if (url == null || !url.startsWith("https://")) {
                Toast.makeText(this, "This download link is not supported.", Toast.LENGTH_LONG).show();
                return;
            }
            enqueueDownload(url, userAgent, contentDisposition, mimeType);
        };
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
        String script = "(function(){if(window.__mukuyuBlobHook)return;window.__mukuyuBlobHook=true;document.addEventListener('click',function(e){var a=e.target&&e.target.closest?e.target.closest('a[download]'):null;if(!a||!a.href||(!a.href.startsWith('blob:')&&!a.href.startsWith('data:')))return;e.preventDefault();var name=a.getAttribute('download')||'Mukuyu-download';fetch(a.href).then(function(r){return r.blob()}).then(function(b){if(b.size>31457280){if(window.MukuyuDownloads)MukuyuDownloads.showMessage('This file is larger than the 30 MB in-app save limit.');return}var reader=new FileReader();reader.onloadend=function(){var d=String(reader.result).split(',')[1]||'';if(window.MukuyuDownloads)MukuyuDownloads.saveBase64(name,b.type||'application/octet-stream',d)};reader.readAsDataURL(b)}).catch(function(){if(window.MukuyuDownloads)MukuyuDownloads.showMessage('The document could not be prepared for download.')})},true)})();";
        view.evaluateJavascript(script, null);
    }

    private void injectWorkspaceCacheBridge(WebView view) {
        if (view != portalWebView || !isTrustedUrl(view.getUrl())) return;
        workspaceCacheNonce = UUID.randomUUID().toString();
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
            + "body{overflow-x:hidden!important;}"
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
        public void saveBase64(String fileName, String mimeType, String base64) {
            long maxBase64Length = ((long) MAX_BLOB_BYTES * 4L / 3L) + 8L;
            if (portalWebView == null || !isTrustedUrl(portalWebView.getUrl())
                || base64 == null || base64.length() > maxBase64Length) return;
            runOnUiThread(() -> saveBlobFromPage(fileName, mimeType, base64));
        }

        @JavascriptInterface
        public void showMessage(String message) {
            if (portalWebView == null || !isTrustedUrl(portalWebView.getUrl()) || message == null) return;
            String safeMessage = message.length() > 240 ? message.substring(0, 240) : message;
            runOnUiThread(() -> Toast.makeText(MainActivity.this, safeMessage, Toast.LENGTH_LONG).show());
        }

        @JavascriptInterface
        public void cacheWorkspaceSnapshot(String nonce, String actorId, String workspaceJson) {
            if (portalWebView == null || !isTrustedUrl(portalWebView.getUrl())
                || nonce == null || !nonce.equals(workspaceCacheNonce)
                || actorId == null || workspaceJson == null
                || workspaceJson.getBytes(StandardCharsets.UTF_8).length > AuthorizedWorkspaceValidator.MAX_BYTES
                || offlineCacheStore == null || syncExecutor.isShutdown()) return;
            long cacheGeneration = workspaceCacheNonceGeneration;
            syncExecutor.execute(() -> {
                try {
                    offlineCacheStore.saveAuthorizedWorkspace(actorId, workspaceJson, cacheGeneration);
                } catch (Exception exception) {
                    android.util.Log.w("MukuyuOffline", "Authorized workspace cache was rejected or not saved ("
                        + exception.getClass().getSimpleName() + ").");
                }
            });
        }

        @JavascriptInterface
        public void cacheAuthorizedModule(String nonce, String actorId, String moduleKey, String moduleJson) {
            if (portalWebView == null || !isTrustedUrl(portalWebView.getUrl())
                || nonce == null || !nonce.equals(workspaceCacheNonce)
                || actorId == null || moduleKey == null || moduleJson == null
                || moduleJson.getBytes(StandardCharsets.UTF_8).length > 4 * 1024 * 1024
                || offlineCacheStore == null || syncExecutor.isShutdown()) return;
            long cacheGeneration = workspaceCacheNonceGeneration;
            syncExecutor.execute(() -> {
                try {
                    offlineCacheStore.saveAuthorizedModule(actorId, moduleKey, moduleJson, cacheGeneration);
                } catch (Exception exception) {
                    android.util.Log.w("MukuyuOffline", "Authorized module cache was rejected or not saved ("
                        + exception.getClass().getSimpleName() + ").");
                }
            });
        }

        @JavascriptInterface
        public String getAuthorizedModule(String nonce, String actorId, String moduleKey, long maxAgeMs) {
            if (portalWebView == null || !isTrustedUrl(portalWebView.getUrl())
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

    private void saveBlobFromPage(String fileName, String mimeType, String base64) {
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            if (bytes.length == 0 || bytes.length > MAX_BLOB_BYTES) {
                Toast.makeText(this, "This file is empty or exceeds the 30 MB save limit.", Toast.LENGTH_LONG).show();
                return;
            }
            pendingBlobBytes = bytes;
            pendingBlobMime = mimeType == null || mimeType.trim().isEmpty() ? "application/octet-stream" : mimeType;
            pendingBlobName = sanitizeFilename(fileName == null ? "Mukuyu-download" : fileName);
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(pendingBlobMime);
            intent.putExtra(Intent.EXTRA_TITLE, pendingBlobName);
            startActivityForResult(intent, REQUEST_SAVE_FILE);
        } catch (Exception exception) {
            pendingBlobBytes = null;
            Toast.makeText(this, "Could not prepare the download.", Toast.LENGTH_LONG).show();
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
        if (requestCode == REQUEST_PICK_FILES) {
            if (filePathCallback != null) {
                Uri[] results = resultCode == RESULT_OK && data != null ? WebChromeClient.FileChooserParams.parseResult(resultCode, data) : null;
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            }
            return;
        }
        if (requestCode == REQUEST_SAVE_FILE) {
            byte[] bytes = pendingBlobBytes;
            String mime = pendingBlobMime;
            pendingBlobBytes = null;
            pendingBlobMime = null;
            pendingBlobName = null;
            if (resultCode != RESULT_OK || data == null || data.getData() == null || bytes == null) return;
            Uri target = data.getData();
            try (OutputStream output = getContentResolver().openOutputStream(target, "w")) {
                if (output == null) throw new IllegalStateException("No output stream");
                output.write(bytes);
                output.flush();
                Toast.makeText(this, "File saved.", Toast.LENGTH_SHORT).show();
                if (mime != null && mime.toLowerCase(Locale.ROOT).contains("pdf")) openPdfViewer(target);
            } catch (Exception exception) {
                Toast.makeText(this, "Could not save the selected file.", Toast.LENGTH_LONG).show();
            }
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
        offlinePanel.setVisibility(View.GONE);
        portalWebView.loadUrl(PORTAL_URL);
    }

    private void retryPortal() {
        if (isNetworkAvailable()) {
            portalWebView.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
            offlinePanel.setVisibility(View.GONE);
            portalWebView.reload();
        } else {
            portalWebView.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
            showOfflineError("Offline: showing the same school portal from saved local data where available.");
            portalWebView.loadUrl(PORTAL_URL);
        }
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
        if (isFinishing() || isDestroyed()) return;
        showOfflineError("Offline: the same school portal remains open; saved local data is used where available.");
    }

    private void beginOfflineSync() {
        if (syncInProgress) return;
        if (offlineCacheStore == null) {
            Toast.makeText(this, offlineDatabaseError == null
                ? "The local offline database is unavailable. No local records were deleted."
                : offlineDatabaseError, Toast.LENGTH_LONG).show();
            return;
        }
        if (!isNetworkAvailable()) {
            Toast.makeText(this, "You are offline. The same school portal remains available with saved local data where supported.", Toast.LENGTH_LONG).show();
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
        if (token == null || token.isEmpty()) promptForPairingCode(null);
        else performOfflineSync(null);
    }

    private void promptForPairingCode(String initialCode) {
        EditText codeInput = new EditText(this);
        codeInput.setSingleLine(true);
        codeInput.setHint("24-character one-use code");
        codeInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        codeInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.AllCaps(), new android.text.InputFilter.LengthFilter(24)});
        codeInput.setPadding(dp(16), dp(8), dp(16), dp(8));
        if (initialCode != null) codeInput.setText(initialCode);
        new AlertDialog.Builder(this)
            .setTitle(initialCode == null ? "Pair this phone" : "Confirm phone pairing")
            .setMessage("This one-use code authorizes this phone with the school HTTPS service; it is not a direct Wi-Fi or hotspot link. It expires after 10 minutes. Pairing requires internet, and confirming a new code replaces this phone's previous pairing token.")
            .setView(codeInput)
            .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
            .setPositiveButton("Pair and sync", (dialog, which) -> {
                String code = codeInput.getText().toString().trim().replaceAll("[^A-Fa-f0-9]", "").toUpperCase(Locale.ROOT);
                if (!code.matches("[A-F0-9]{24}")) {
                    Toast.makeText(this, "Enter the complete 24-character pairing code.", Toast.LENGTH_LONG).show();
                    return;
                }
                performOfflineSync(code);
            })
            .show();
    }

    private void performOfflineSync(String pairingCode) {
        performOfflineSync(pairingCode, false);
    }

    private void performOfflineSync(String pairingCode, boolean backgroundRefresh) {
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
                String token = pairingCode == null ? offlineCacheStore.getToken() : null;
                if (pairingCode != null) {
                    JSONObject pairRequest = new JSONObject();
                    pairRequest.put("code", pairingCode);
                    pairRequest.put("deviceName", "Mukuyu Android phone");
                    JSONObject pairResponse = postSyncJson("/api/offline-sync/pair", pairRequest, null);
                    token = pairResponse.optString("token", "");
                    if (token.length() < 40) throw new java.io.IOException("The school server did not return a valid phone pairing token.");
                    offlineCacheStore.saveToken(token);
                }
                if (token == null || token.isEmpty()) throw new java.io.IOException("Pair this phone with a Super Admin one-use code before syncing.");
                JSONObject syncRequest = new JSONObject();
                JSONArray queuedChanges = offlineCacheStore.getSyncChanges();
                syncRequest.put("changes", queuedChanges);
                JSONObject syncResponse;
                try {
                    syncResponse = postSyncJson("/api/offline-sync", syncRequest, token);
                } catch (SyncHttpException exception) {
                    if (exception.statusCode == 401) {
                        offlineCacheStore.clearToken();
                        throw new java.io.IOException("This phone's pairing is no longer valid. Its saved offline snapshot was kept. Tap Sync and pair again with a new Super Admin code.", exception);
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
                offlineCacheStore.applySyncResult(snapshot, applied, conflicts, timestamp);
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
        offlinePanel.setVisibility(View.GONE);
        portalWebView.setVisibility(View.VISIBLE);
        refreshConnectionStatus();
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
                ? "Pending local changes will synchronize automatically while this phone is paired."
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
            String token = offlineCacheStore.getToken();
            if (token == null || token.isEmpty()) return;
            String savedAt = offlineCacheStore.getSavedAt();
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

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        portalWebView.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        updateHandler.removeCallbacksAndMessages(null);
        syncExecutor.shutdownNow();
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
            portalWebView.setWebChromeClient(null);
            portalWebView.setWebViewClient(null);
            portalWebView.destroy();
        }
        if (!syncInProgress && offlineCacheStore != null) offlineCacheStore.close();
        super.onDestroy();
    }
}
