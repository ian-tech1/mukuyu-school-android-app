package com.mukuyujuniorschool.portal.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine.FailureKind;
import com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine.LinkState;
import com.mukuyujuniorschool.portal.sync.ConnectivityStateMachine.Transition;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import org.junit.Test;

/** Debounce/state-machine and distinct-failure classification. */
public final class ConnectivityStateMachineTest {

    @Test
    public void flapInsideDebounceWindowEmitsNothing() {
        ConnectivityStateMachine machine =
                new ConnectivityStateMachine(LinkState.ONLINE, 1_500L);
        assertNull(machine.offer(LinkState.OFFLINE,
                FailureKind.NO_INTERNET, 0L));
        assertNull(machine.offer(LinkState.ONLINE, FailureKind.NONE, 500L));
        assertNull(machine.poll(5_000L));
        assertEquals(LinkState.ONLINE, machine.current());
    }

    @Test
    public void stableOfflineEmitsOnceAfterDebounce() {
        ConnectivityStateMachine machine =
                new ConnectivityStateMachine(LinkState.ONLINE, 1_500L);
        assertNull(machine.offer(LinkState.OFFLINE,
                FailureKind.NO_INTERNET, 0L));
        assertNull(machine.poll(1_499L));
        Transition transition = machine.poll(1_500L);
        assertNotNull(transition);
        assertEquals(LinkState.ONLINE, transition.from);
        assertEquals(LinkState.OFFLINE, transition.to);
        assertEquals(FailureKind.NO_INTERNET, transition.failure);
        assertFalse(transition.syncNow());
        // Exactly once: further polls/offers of the same state are silent.
        assertNull(machine.poll(10_000L));
        assertNull(machine.offer(LinkState.OFFLINE,
                FailureKind.NO_INTERNET, 10_000L));
    }

    @Test
    public void reconnectSyncsExactlyOncePerStableTransition() {
        ConnectivityStateMachine machine =
                new ConnectivityStateMachine(LinkState.OFFLINE, 1_000L);
        machine.offer(LinkState.ONLINE, FailureKind.NONE, 0L);
        // Flap back offline inside the window, then online again.
        machine.offer(LinkState.OFFLINE, FailureKind.NO_INTERNET, 400L);
        machine.offer(LinkState.ONLINE, FailureKind.NONE, 600L);
        assertNull(machine.poll(1_599L));
        Transition transition = machine.poll(1_600L);
        assertNotNull(transition);
        assertTrue(transition.syncNow());
        assertNull(machine.poll(60_000L));
    }

    @Test
    public void candidateChangeRestartsDebounceTimer() {
        ConnectivityStateMachine machine =
                new ConnectivityStateMachine(LinkState.ONLINE, 1_000L);
        machine.offer(LinkState.SERVER_UNREACHABLE,
                FailureKind.SERVER_UNREACHABLE, 0L);
        machine.offer(LinkState.OFFLINE, FailureKind.NO_INTERNET, 900L);
        assertNull(machine.poll(1_000L));
        Transition transition = machine.poll(1_900L);
        assertNotNull(transition);
        assertEquals(LinkState.OFFLINE, transition.to);
    }

    @Test
    public void candidateForDistinguishesLinkFromHealth() {
        assertEquals(LinkState.OFFLINE,
                ConnectivityStateMachine.candidateFor(false,
                        FailureKind.NONE));
        assertEquals(LinkState.ONLINE,
                ConnectivityStateMachine.candidateFor(true,
                        FailureKind.NONE));
        assertEquals(LinkState.SERVER_UNREACHABLE,
                ConnectivityStateMachine.candidateFor(true,
                        FailureKind.TIMEOUT));
        // Auth expiry: server answered, link is online.
        assertEquals(LinkState.ONLINE,
                ConnectivityStateMachine.candidateFor(true,
                        FailureKind.AUTH_EXPIRED));
    }

    @Test
    public void classifyDistinguishesFailureCauses() {
        assertEquals(FailureKind.AUTH_EXPIRED,
                ConnectivityStateMachine.classify(null, 401, true));
        assertEquals(FailureKind.AUTH_EXPIRED,
                ConnectivityStateMachine.classify(null, 403, true));
        assertEquals(FailureKind.SERVER_UNREACHABLE,
                ConnectivityStateMachine.classify(null, 503, true));
        assertEquals(FailureKind.NO_INTERNET,
                ConnectivityStateMachine.classify(
                        new UnknownHostException(), 0, false));
        assertEquals(FailureKind.SERVER_UNREACHABLE,
                ConnectivityStateMachine.classify(
                        new UnknownHostException(), 0, true));
        assertEquals(FailureKind.SERVER_UNREACHABLE,
                ConnectivityStateMachine.classify(
                        new ConnectException(), 0, true));
        assertEquals(FailureKind.TIMEOUT,
                ConnectivityStateMachine.classify(
                        new SocketTimeoutException(), 0, true));
    }

    @Test
    public void userMessagesAreDistinctPerCause() {
        String noInternet = ConnectivityStateMachine.userMessage(
                FailureKind.NO_INTERNET);
        String unreachable = ConnectivityStateMachine.userMessage(
                FailureKind.SERVER_UNREACHABLE);
        String timeout = ConnectivityStateMachine.userMessage(
                FailureKind.TIMEOUT);
        String auth = ConnectivityStateMachine.userMessage(
                FailureKind.AUTH_EXPIRED);
        assertTrue(noInternet.contains("No internet"));
        assertTrue(unreachable.contains("server"));
        assertTrue(timeout.contains("too long"));
        assertTrue(auth.contains("expired"));
        assertFalse(noInternet.equals(unreachable));
        assertFalse(timeout.equals(unreachable));
    }
}
