package com.mukuyujuniorschool.portal.offlineauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager.SessionStatus;
import java.security.GeneralSecurityException;
import org.junit.Test;

/**
 * Cached-session behaviour: no repeated PIN/password while a scoped,
 * unexpired session lives; PIN again after TTL/logout; fail closed on
 * scope mismatch, tampering and authorisation expiry. Fake values only.
 */
public final class CachedSessionTest {

    private static final char[] TEST_PIN = "135790".toCharArray();
    private static final long T0 = 1_796_990_400_000L;
    private static final long HOUR = 60L * 60L * 1000L;
    private static final long DAY = 24L * HOUR;

    private static final class FakeClock implements AuthClock {
        long wall;
        long elapsed;

        FakeClock(long wall) { this.wall = wall; }

        @Override public long wallMillis() { return wall; }
        @Override public long elapsedRealtimeMillis() { return elapsed; }

        void advance(long millis) { wall += millis; elapsed += millis; }
    }

    private static final class FakeOuterWrap implements OuterWrap {
        @Override public byte[] wrap(byte[] plaintext) {
            byte[] out = new byte[plaintext.length + 1];
            out[0] = 0x5a;
            for (int i = 0; i < plaintext.length; i++) {
                out[i + 1] = (byte) (plaintext[i] ^ 0xa5);
            }
            return out;
        }

        @Override public byte[] unwrap(byte[] wrapped)
                throws GeneralSecurityException {
            if (wrapped == null || wrapped.length < 1 || wrapped[0] != 0x5a) {
                throw new GeneralSecurityException("bad fake wrap");
            }
            byte[] out = new byte[wrapped.length - 1];
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) (wrapped[i + 1] ^ 0xa5);
            }
            return out;
        }
    }

    private OfflineAuthManager enrolled(InMemoryOfflineAuthStorage storage,
                                        FakeClock clock) throws Exception {
        OfflineAuthManager manager =
                new OfflineAuthManager(storage, new FakeOuterWrap(), clock);
        manager.enrol(TEST_PIN, "test-account-1", RoleCategory.STAFF,
                clock.wall, Pbkdf2Sha256.MIN_ITERATIONS);
        return manager;
    }

    @Test
    public void pinUnlockCachesSessionSoReentryNeedsNoPin() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        assertEquals(SessionStatus.NONE,
                manager.validateSession("test-account-1", null, null));
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS,
                manager.unlock(TEST_PIN).status);
        assertEquals(SessionStatus.VALID,
                manager.validateSession("test-account-1", null, null));
        assertTrue(manager.hasSession());
        assertNotNull(manager.currentSessionOrNull());
    }

    @Test
    public void sessionExpiresAfterTtlAndLocks() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        manager.unlock(TEST_PIN);
        clock.advance(OfflineAuthManager.SESSION_TTL_MILLIS + 1L);
        assertEquals(SessionStatus.EXPIRED,
                manager.validateSession("test-account-1", null, null));
        assertFalse(manager.hasSession());
        // Locked, not deleted data: PIN still unlocks afterwards.
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS,
                manager.unlock(TEST_PIN).status);
    }

    @Test
    public void logoutLocksSessionImmediately() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        manager.unlock(TEST_PIN);
        manager.clearSession();
        assertEquals(SessionStatus.NONE,
                manager.validateSession("test-account-1", null, null));
        assertTrue(manager.isEnrolled());
    }

    @Test
    public void establishSessionRequiresEnrolledAccountMatch()
            throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        assertFalse(manager.establishSession("someone-else", "school-1",
                "teacher"));
        assertEquals(SessionStatus.NONE,
                manager.validateSession(null, null, null));
        assertTrue(manager.establishSession("test-account-1", "school-1",
                "teacher"));
        assertEquals(SessionStatus.VALID, manager.validateSession(
                "test-account-1", "school-1", "teacher"));
    }

    @Test
    public void scopeMismatchFailsClosed() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        manager.establishSession("test-account-1", "school-1", "teacher");
        assertEquals(SessionStatus.ACCOUNT_MISMATCH,
                manager.validateSession("test-account-2", null, null));
        assertEquals(SessionStatus.SCOPE_MISMATCH, manager.validateSession(
                "test-account-1", "school-2", "teacher"));
        // Stale-scope session is cleared, so PIN unlock establishes
        // a fresh scope instead of looping setup -> shell -> setup.
        assertEquals(SessionStatus.NONE, manager.validateSession(
                "test-account-1", "school-1", "parent"));
        manager.unlock(TEST_PIN);
        assertEquals(SessionStatus.VALID, manager.validateSession(
                "test-account-1", null, "parent"));
    }

    @Test
    public void onlineLoginRenewalRestoresExpiredSession()
            throws Exception {
        // MainActivity ALREADY_READY sequence on trusted online
        // login: recordServerContact first, then establishSession.
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        manager.unlock(TEST_PIN);
        clock.advance(13L * HOUR); // past the 12h session TTL
        assertEquals(SessionStatus.EXPIRED,
                manager.validateSession("test-account-1", null, null));
        assertTrue(manager.recordServerContact("test-account-1",
                clock.wall, RoleCategory.STAFF));
        assertTrue(manager.establishSession("test-account-1", null,
                "teacher"));
        assertEquals(SessionStatus.VALID, manager.validateSession(
                "test-account-1", "", "teacher"));
        // A different detected account renews/creates nothing.
        manager.clearSession();
        assertFalse(manager.recordServerContact("someone-else",
                clock.wall, RoleCategory.STAFF));
        assertFalse(manager.establishSession("someone-else", null,
                "teacher"));
        assertEquals(SessionStatus.NONE,
                manager.validateSession("test-account-1", null, null));
    }

    @Test
    public void sessionNeverOutlivesAuthorisationWindow() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        // 29d23h after last server contact: session capped at 30d window.
        clock.advance(30L * DAY - HOUR);
        assertTrue(manager.establishSession("test-account-1", null, null));
        clock.advance(2L * HOUR);
        assertEquals(SessionStatus.AUTHORISATION_EXPIRED,
                manager.validateSession("test-account-1", null, null));
        assertFalse(manager.establishSession("test-account-1", null, null));
    }

    @Test
    public void legacyPlaintextOrTamperedSessionIsRejected()
            throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        // Pre-slice-E format: bare account id. Must not be trusted.
        storage.put("offline_auth_session_v1", "test-account-1");
        assertEquals(SessionStatus.CORRUPT,
                manager.validateSession("test-account-1", null, null));
        assertNull(manager.currentSessionOrNull());
        manager.unlock(TEST_PIN);
        String wrapped = storage.get("offline_auth_session_v1");
        assertNotNull(wrapped);
        assertFalse(wrapped.contains("test-account-1"));
        storage.put("offline_auth_session_v1",
                wrapped.substring(0, wrapped.length() - 2) + "00");
        assertEquals(SessionStatus.CORRUPT,
                manager.validateSession("test-account-1", null, null));
    }

    @Test
    public void serverContactRenewsLiveSessionButCreatesNone()
            throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        clock.advance(HOUR);
        assertTrue(manager.recordServerContact(clock.wall, null));
        assertEquals(SessionStatus.NONE,
                manager.validateSession("test-account-1", null, null));
        manager.unlock(TEST_PIN);
        clock.advance(11L * HOUR);
        assertTrue(manager.recordServerContact(clock.wall, null));
        clock.advance(11L * HOUR);
        assertEquals(SessionStatus.VALID,
                manager.validateSession("test-account-1", null, null));
    }

    @Test
    public void serverContactRenewalIsMonotonic() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        clock.advance(10L * DAY);
        assertTrue(manager.recordServerContact("test-account-1",
                clock.wall, RoleCategory.STAFF));
        long expires = manager.authorisationExpiresAtMillis("test-account-1");
        // A stale/rolled-back reading must not shorten the window.
        assertTrue(manager.recordServerContact("test-account-1",
                T0, RoleCategory.STAFF));
        assertEquals(expires,
                manager.authorisationExpiresAtMillis("test-account-1"));
        assertFalse(manager.recordServerContact("test-account-1",
                0L, RoleCategory.STAFF));
    }

    @Test
    public void clockRollbackDoesNotExtendCachedSession() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0);
        OfflineAuthManager manager = enrolled(storage, clock);
        manager.unlock(TEST_PIN);
        // Observe a later wall time via renewal, then roll the
        // device clock back past the session TTL: expiry is judged
        // against the latest observed time, not the rolled-back one.
        clock.advance(13L * HOUR);
        // A failed PIN attempt observes the later wall time without
        // touching the cached session.
        manager.unlock("000000".toCharArray());
        clock.wall = T0 + HOUR;
        assertEquals(SessionStatus.EXPIRED,
                manager.validateSession("test-account-1", null, null));
    }
}
