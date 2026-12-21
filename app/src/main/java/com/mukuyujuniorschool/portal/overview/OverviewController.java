package com.mukuyujuniorschool.portal.overview;

import android.os.Handler;
import android.os.Looper;
import com.mukuyujuniorschool.portal.shell.ShellDataGateway;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;

/**
 * Loads scoped Overview/Interventions figures through the shell data
 * gateway (database opened off the main thread, work on the gateway
 * executor, callbacks on the main thread). Scope changes are debounced
 * and token-guarded so a burst of picker callbacks (structure load,
 * stream load, user change) runs one query and only the latest result
 * is delivered. Errors are delivered inline to the caller, never as a
 * toast, so a missing database cannot spam the user.
 */
public final class OverviewController {
    public interface Callback {
        void onResult(OverviewAnalytics.Result result);
        void onError(String message);
    }

    /**
     * If the gateway/database never calls back, surface an inline
     * error (with Retry in the UI) instead of leaving the Overview
     * sections on their loading placeholder forever. A result that
     * still arrives after the timeout is delivered and replaces the
     * error, so a merely slow device is not punished.
     */
    static final long LOAD_TIMEOUT_MS = 20_000L;

    private final ShellDataGateway gateway;
    private final String accountId;
    private final String schoolId;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable pending;
    private int token;

    public OverviewController(ShellDataGateway gateway, String accountId,
                              String schoolId) {
        this.gateway = gateway;
        this.accountId = accountId;
        this.schoolId = schoolId;
    }

    public void load(final OverviewAnalytics.Scope scope,
                     final Callback callback) {
        final int loadToken = ++token;
        if (pending != null) main.removeCallbacks(pending);
        // finished[0] flips once a real result/error is delivered;
        // the timeout error deliberately does not set it, so a late
        // result can still replace the timeout message.
        final boolean[] finished = new boolean[1];
        final Callback guarded = new Callback() {
            @Override public void onResult(
                    OverviewAnalytics.Result result) {
                if (finished[0]) return;
                finished[0] = true;
                callback.onResult(result);
            }

            @Override public void onError(String message) {
                if (finished[0]) return;
                finished[0] = true;
                callback.onError(message);
            }
        };
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (loadToken == token && !finished[0]) {
                    callback.onError("loading the figures on this "
                            + "device timed out. Tap Retry, or reopen "
                            + "Overview if it keeps happening.");
                }
            }
        }, LOAD_TIMEOUT_MS);
        pending = new Runnable() {
            @Override public void run() {
                if (loadToken != token) return;
                gateway.loadDatabase(
                        new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                            @Override public void onResult(
                                    final MukuyuNativeDatabase db) {
                                if (loadToken != token) return;
                                if (db == null) {
                                    guarded.onError("Overview figures are "
                                            + "not available on this device "
                                            + "yet.");
                                    return;
                                }
                                final OverviewAnalytics.Result[] holder =
                                        new OverviewAnalytics.Result[1];
                                gateway.runBackground(new Runnable() {
                                    @Override public void run() {
                                        holder[0] = new OverviewRepository(
                                                db, accountId, schoolId)
                                                .load(scope);
                                    }
                                }, new ShellDataGateway.Callback<Boolean>() {
                                    @Override public void onResult(
                                            Boolean value) {
                                        if (loadToken != token) return;
                                        if (holder[0] == null) {
                                            guarded.onError("Overview "
                                                    + "figures could not be "
                                                    + "computed on this "
                                                    + "device.");
                                        } else {
                                            guarded.onResult(holder[0]);
                                        }
                                    }

                                    @Override public void onError(
                                            String message) {
                                        if (loadToken == token) {
                                            guarded.onError(message);
                                        }
                                    }
                                });
                            }

                            @Override public void onError(String message) {
                                if (loadToken == token) {
                                    guarded.onError(message);
                                }
                            }
                        });
            }
        };
        main.postDelayed(pending, 300);
    }

    /** Drop any queued load (route changed / view replaced). */
    public void cancel() {
        token++;
        if (pending != null) main.removeCallbacks(pending);
        pending = null;
    }
}
