package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine.FailureKind;
import com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine.LinkState;
import com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine.Transition;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Android glue for {@link ConnectivityStateMachine}: one shared watcher
 * for MainActivity (WebView portal) and NativeShellActivity (native
 * shell) so both switch online/offline the same way.
 *
 * <p>Validated-internet callbacks alone cannot tell "no internet" from
 * "internet but school server down", so when Android reports a
 * validated network this watcher also probes the native API
 * capabilities endpoint (unauthenticated, throttled) and feeds the
 * outcome into the debounced state machine. Listeners only ever see
 * stable transitions, on the main thread; the current screen/route is
 * the listener's to preserve (nothing here navigates).
 *
 * <p>Health probing is best-effort diagnostics: a probe failure never
 * blocks offline work, and sync itself still runs through the existing
 * SyncScheduler/SyncEngine/outbox path on an ONLINE transition.
 */
public final class ConnectivityWatcher {

    public interface Listener {
        /** Stable, debounced transition. Called on the main thread. */
        void onLinkTransition(Transition transition);
    }

    /** Minimum gap between health probes, however chatty callbacks get. */
    static final long PROBE_THROTTLE_MILLIS = 10_000L;

    private final Context appContext;
    private final Listener listener;
    private final ConnectivityStateMachine machine;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService probeExecutor;
    private ConnectivityManager.NetworkCallback callback;
    private boolean started;
    private boolean probeInFlight;
    private long lastProbeAtMillis;
    private FailureKind lastHealthFailure = FailureKind.NONE;

    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            Transition transition = machine.poll(SystemClock.elapsedRealtime());
            if (transition != null) {
                listener.onLinkTransition(transition);
            } else {
                schedulePoll();
            }
        }
    };

    public ConnectivityWatcher(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
        this.machine = new ConnectivityStateMachine(
                hasValidatedInternet(appContext)
                        ? LinkState.ONLINE : LinkState.OFFLINE,
                ConnectivityStateMachine.DEFAULT_DEBOUNCE_MILLIS);
    }

    public LinkState currentState() { return machine.current(); }

    public FailureKind lastFailure() { return machine.lastFailure(); }

    /** True only for validated internet (captive portals do not count). */
    public static boolean hasValidatedInternet(Context context) {
        try {
            ConnectivityManager manager = (ConnectivityManager)
                    context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network network = manager.getActiveNetwork();
                if (network == null) return false;
                NetworkCapabilities capabilities =
                        manager.getNetworkCapabilities(network);
                return capabilities != null
                        && capabilities.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && capabilities.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            }
            NetworkInfo info = manager.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (RuntimeException failure) {
            return false;
        }
    }

    public void start() {
        if (started) return;
        started = true;
        ConnectivityManager manager = (ConnectivityManager)
                appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return;
        callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                onNetworkSignal();
            }

            @Override public void onLost(Network network) {
                onNetworkSignal();
            }

            @Override public void onCapabilitiesChanged(
                    Network network, NetworkCapabilities capabilities) {
                onNetworkSignal();
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                manager.registerDefaultNetworkCallback(callback);
            } else {
                manager.registerNetworkCallback(
                        new NetworkRequest.Builder()
                                .addCapability(NetworkCapabilities
                                        .NET_CAPABILITY_INTERNET)
                                .build(),
                        callback);
            }
        } catch (RuntimeException failure) {
            callback = null;
        }
        // Settle the initial state against reality (incl. health probe)
        // instead of trusting the constructor snapshot forever.
        onNetworkSignal();
    }

    public void stop() {
        started = false;
        synchronized (this) {
            if (probeExecutor != null) {
                probeExecutor.shutdownNow();
                probeExecutor = null;
            }
            probeInFlight = false;
        }
        handler.removeCallbacksAndMessages(null);
        if (callback != null) {
            ConnectivityManager manager = (ConnectivityManager)
                    appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            try {
                if (manager != null) manager.unregisterNetworkCallback(callback);
            } catch (RuntimeException ignored) { }
            callback = null;
        }
    }

    private void onNetworkSignal() {
        if (!started) return;
        if (!hasValidatedInternet(appContext)) {
            offer(LinkState.OFFLINE, FailureKind.NO_INTERNET);
            return;
        }
        probeHealth();
    }

    private void offer(LinkState candidate, FailureKind failure) {
        Transition transition = machine.offer(
                candidate, failure, SystemClock.elapsedRealtime());
        if (transition != null) {
            handler.post(() -> {
                if (started) listener.onLinkTransition(transition);
            });
        } else {
            schedulePoll();
        }
    }

    private void schedulePoll() {
        long wait = machine.millisUntilTransition(
                SystemClock.elapsedRealtime());
        handler.removeCallbacksAndMessages(null);
        if (wait >= 0L && started) {
            handler.postDelayed(pollRunnable, wait + 50L);
        }
    }

    /**
     * Throttled API health probe (capabilities handshake). Distinguishes
     * server-unreachable/timeout/auth-expired from plain no-internet.
     */
    private void probeHealth() {
        long now = SystemClock.elapsedRealtime();
        synchronized (this) {
            if (probeInFlight) return;
            if (now - lastProbeAtMillis < PROBE_THROTTLE_MILLIS
                    && machine.current() != LinkState.OFFLINE) {
                // Recent probe result still stands; re-offer it so a
                // pending candidate keeps its debounce timer honest.
                offer(ConnectivityStateMachine.candidateFor(
                        true, lastHealthFailure), lastHealthFailure);
                return;
            }
            probeInFlight = true;
            lastProbeAtMillis = now;
        }
        final String baseUrl = NativeSyncFlags.fromContext(appContext).baseUrl();
        ExecutorService executor;
        synchronized (this) {
            if (probeExecutor == null || probeExecutor.isShutdown()) {
                probeExecutor = Executors.newSingleThreadExecutor();
            }
            executor = probeExecutor;
        }
        executor.execute(() -> {
            FailureKind failure;
            try {
                new NativeSyncClient(new HttpSyncTransport(
                        baseUrl, versionCode())).capabilities();
                failure = FailureKind.NONE;
            } catch (NativeSyncClient.ApiException api) {
                failure = ConnectivityStateMachine.classify(
                        api, api.httpStatus, true);
                // A 4xx other than auth still proves the server answers.
                if (api.httpStatus >= 400 && api.httpStatus < 500
                        && failure == FailureKind.UNKNOWN) {
                    failure = FailureKind.NONE;
                }
            } catch (IOException io) {
                failure = ConnectivityStateMachine.classify(io, 0, true);
            } catch (RuntimeException unexpected) {
                failure = FailureKind.UNKNOWN;
            }
            synchronized (ConnectivityWatcher.this) {
                probeInFlight = false;
                lastHealthFailure = failure;
            }
            if (!started) return;
            if (failure != FailureKind.NONE
                    && failure != FailureKind.AUTH_EXPIRED) {
                // Server still unreachable: re-probe periodically so
                // recovery is detected even with no new callback.
                handler.postDelayed(this::onNetworkSignal,
                        PROBE_THROTTLE_MILLIS);
            }
            if (!hasValidatedInternet(appContext)) {
                offer(LinkState.OFFLINE, FailureKind.NO_INTERNET);
            } else {
                offer(ConnectivityStateMachine.candidateFor(true, failure),
                        failure);
            }
        });
    }

    private int versionCode() {
        try {
            return appContext.getPackageManager()
                    .getPackageInfo(appContext.getPackageName(), 0).versionCode;
        } catch (Exception failure) {
            return 0;
        }
    }
}
