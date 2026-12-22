package com.mukuyujuniorschool.portal.sync;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/**
 * Debounced online/offline state machine (master parity slice E).
 *
 * <p>Raw connectivity callbacks flap (Wi-Fi↔mobile handover, captive
 * portals, brief signal loss). Acting on every callback reloaded the
 * portal, re-ran sync and flipped the header pill repeatedly. This
 * machine only emits a {@link Transition} after a candidate state has
 * been continuously observed for {@code debounceMillis}; a candidate
 * that reverts inside the window is discarded silently. Exactly one
 * transition is emitted per stable change, so "auto-sync on reconnect"
 * fires once per genuine reconnect (the outbox/SyncEngine idempotency
 * remains the second line of defence).
 *
 * <p>Three link states, because "has a network" and "can reach the
 * school server" are different facts the user must be told apart:
 * {@link LinkState#OFFLINE} (no validated internet),
 * {@link LinkState#SERVER_UNREACHABLE} (validated internet, API health
 * probe failing) and {@link LinkState#ONLINE} (validated + healthy).
 * Auth expiry is deliberately NOT a link state: the server answered, so
 * the link is online and the failure is reported separately via
 * {@link FailureKind#AUTH_EXPIRED}.
 *
 * <p>Pure Java, clock injected by the caller: fully unit-testable.
 */
public final class ConnectivityStateMachine {

    public enum LinkState { ONLINE, OFFLINE, SERVER_UNREACHABLE }

    /** Distinct, user-facing failure causes. Never conflated in UI text. */
    public enum FailureKind {
        NONE,
        NO_INTERNET,
        SERVER_UNREACHABLE,
        TIMEOUT,
        AUTH_EXPIRED,
        UNKNOWN
    }

    /** One stable state change. {@code syncNow} is true only into ONLINE. */
    public static final class Transition {
        public final LinkState from;
        public final LinkState to;
        public final FailureKind failure;

        Transition(LinkState from, LinkState to, FailureKind failure) {
            this.from = from;
            this.to = to;
            this.failure = failure;
        }

        /** Auto-sync exactly once per debounced reconnect. */
        public boolean syncNow() {
            return to == LinkState.ONLINE && from != LinkState.ONLINE;
        }
    }

    public static final long DEFAULT_DEBOUNCE_MILLIS = 1_500L;

    private final long debounceMillis;
    private LinkState current;
    private LinkState pending;
    private long pendingSinceMillis;
    private FailureKind lastFailure = FailureKind.NONE;

    public ConnectivityStateMachine(LinkState initial, long debounceMillis) {
        this.current = initial == null ? LinkState.OFFLINE : initial;
        this.debounceMillis = Math.max(0L, debounceMillis);
    }

    public synchronized LinkState current() { return current; }

    public synchronized FailureKind lastFailure() { return lastFailure; }

    /**
     * Offer an observed candidate state at {@code nowMillis}. Returns a
     * transition only when the candidate has already been stable for the
     * debounce window (callers also {@link #poll} on a timer so a stable
     * candidate emits even with no further callbacks).
     */
    public synchronized Transition offer(LinkState candidate,
                                         FailureKind failure,
                                         long nowMillis) {
        if (candidate == null) return null;
        if (failure != null && failure != FailureKind.NONE) {
            lastFailure = failure;
        }
        if (candidate == current) {
            pending = null;
            if (candidate == LinkState.ONLINE
                    && (failure == null || failure == FailureKind.NONE)) {
                lastFailure = FailureKind.NONE;
            }
            return null;
        }
        if (candidate != pending) {
            pending = candidate;
            pendingSinceMillis = nowMillis;
            return null;
        }
        return pollLocked(nowMillis);
    }

    /** Emit the pending transition if its debounce window has elapsed. */
    public synchronized Transition poll(long nowMillis) {
        return pollLocked(nowMillis);
    }

    private Transition pollLocked(long nowMillis) {
        if (pending == null || pending == current) return null;
        if (nowMillis - pendingSinceMillis < debounceMillis) return null;
        Transition transition = new Transition(current, pending, lastFailure);
        current = pending;
        pending = null;
        if (current == LinkState.ONLINE) lastFailure = FailureKind.NONE;
        return transition;
    }

    /** Milliseconds until {@link #poll} could emit, or -1 if none pending. */
    public synchronized long millisUntilTransition(long nowMillis) {
        if (pending == null) return -1L;
        return Math.max(0L, debounceMillis - (nowMillis - pendingSinceMillis));
    }

    /**
     * Candidate state from the two independent facts: Android validated
     * internet, and the API health probe outcome. A health failure with
     * no validated network is plain offline; auth expiry means the
     * server answered, so the link itself is online.
     */
    public static LinkState candidateFor(boolean validatedInternet,
                                         FailureKind healthFailure) {
        if (!validatedInternet) return LinkState.OFFLINE;
        if (healthFailure == null || healthFailure == FailureKind.NONE
                || healthFailure == FailureKind.AUTH_EXPIRED) {
            return LinkState.ONLINE;
        }
        return LinkState.SERVER_UNREACHABLE;
    }

    /**
     * Classify a transport/API failure into a distinct kind. HTTP status
     * wins when present (401/403 = auth expired, 5xx = server
     * unreachable); otherwise the exception type decides, and a failure
     * with no validated network is reported as no-internet rather than
     * blaming the server.
     */
    public static FailureKind classify(Throwable failure, int httpStatus,
                                       boolean validatedInternet) {
        if (httpStatus == 401 || httpStatus == 403) {
            return FailureKind.AUTH_EXPIRED;
        }
        if (httpStatus >= 500) return FailureKind.SERVER_UNREACHABLE;
        if (!validatedInternet) return FailureKind.NO_INTERNET;
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof SocketTimeoutException) {
                return FailureKind.TIMEOUT;
            }
            if (cursor instanceof UnknownHostException
                    || cursor instanceof ConnectException) {
                return FailureKind.SERVER_UNREACHABLE;
            }
            cursor = cursor.getCause();
        }
        if (failure instanceof IOException) return FailureKind.SERVER_UNREACHABLE;
        return FailureKind.UNKNOWN;
    }

    /** Plain-language, cause-specific message; saved work is always safe. */
    public static String userMessage(FailureKind kind) {
        if (kind == null) kind = FailureKind.UNKNOWN;
        switch (kind) {
            case NO_INTERNET:
                return "No internet connection. You are working offline; "
                        + "changes are saved on this device and will sync "
                        + "automatically when you reconnect.";
            case SERVER_UNREACHABLE:
                return "Your phone has internet, but the school server "
                        + "could not be reached. You are working offline; "
                        + "changes are saved on this device and will sync "
                        + "automatically.";
            case TIMEOUT:
                return "The school server took too long to respond. "
                        + "You are working offline; changes are saved on "
                        + "this device and will sync automatically.";
            case AUTH_EXPIRED:
                return "Your sign-in has expired. Connect and sign in "
                        + "again to resume syncing; work saved on this "
                        + "device is kept.";
            case NONE:
                return "Back online. Syncing your saved changes now.";
            default:
                return "Connection problem. You are working offline; "
                        + "changes are saved on this device.";
        }
    }
}
