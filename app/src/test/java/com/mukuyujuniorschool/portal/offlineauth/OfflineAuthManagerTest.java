package com.mukuyujuniorschool.portal.offlineauth;

import org.junit.Test;

import java.security.GeneralSecurityException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Enrol/unlock, lockout, clock-tamper and expiry behaviour. All PINs here
 * are fake test values. Enrolment uses the 100k iteration floor to keep
 * the suite fast while exercising the real KDF path.
 */
public final class OfflineAuthManagerTest {

    private static final char[] TEST_PIN = "135790".toCharArray();
    private static final char[] WRONG_PIN = "024681".toCharArray();
    private static final long T0 = 1_796_990_400_000L;
    private static final long DAY = 24L * 60L * 60L * 1000L;

    private static final class FakeClock implements AuthClock {
        long wall;
        long elapsed;

        FakeClock(long wall, long elapsed) {
            this.wall = wall;
            this.elapsed = elapsed;
        }

        @Override
        public long wallMillis() {
            return wall;
        }

        @Override
        public long elapsedRealtimeMillis() {
            return elapsed;
        }

        void advance(long millis) {
            wall += millis;
            elapsed += millis;
        }
    }

    /** Reversible stand-in for the Keystore wrap; transforms bytes so tests prove it is applied. */
    private static final class FakeOuterWrap implements OuterWrap {
        @Override
        public byte[] wrap(byte[] plaintext) {
            byte[] out = new byte[plaintext.length + 1];
            out[0] = 0x5a;
            for (int i = 0; i < plaintext.length; i++) out[i + 1] = (byte) (plaintext[i] ^ 0xa5);
            return out;
        }

        @Override
        public byte[] unwrap(byte[] wrapped) throws GeneralSecurityException {
            if (wrapped == null || wrapped.length < 1 || wrapped[0] != 0x5a) {
                throw new GeneralSecurityException("bad fake wrap");
            }
            byte[] out = new byte[wrapped.length - 1];
            for (int i = 0; i < out.length; i++) out[i] = (byte) (wrapped[i + 1] ^ 0xa5);
            return out;
        }
    }

    private OfflineAuthManager enrolledManager(InMemoryOfflineAuthStorage storage,
                                               FakeClock clock, RoleCategory role) throws Exception {
        OfflineAuthManager manager = new OfflineAuthManager(storage, new FakeOuterWrap(), clock);
        manager.enrol(TEST_PIN, "test-account-1", role, clock.wall, Pbkdf2Sha256.MIN_ITERATIONS);
        return manager;
    }

    @Test
    public void enrolAndUnlockWithCorrectPin() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        assertTrue(manager.isEnrolled());
        OfflineAuthManager.UnlockResult result = manager.unlock(TEST_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, result.status);
        assertNotNull(result.dek());
        assertEquals(32, result.dek().length);
        assertTrue(manager.hasSession());
        assertEquals(T0 + 30 * DAY, result.authorisationExpiresAtMillis);
    }

    @Test
    public void wrongPinRejectedAndNoPlaintextPinStored() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        assertEquals(OfflineAuthManager.UnlockStatus.WRONG_PIN, manager.unlock(WRONG_PIN).status);
        String record = storage.get("offline_auth_record_v1");
        assertNotNull(record);
        for (String line : record.split("\n")) {
            String value = line.substring(line.indexOf('=') + 1);
            assertFalse("stored value must not be the PIN", value.equals(new String(TEST_PIN)));
        }
        assertTrue(record.contains("kdf=PBKDF2-HMAC-SHA256"));
        assertTrue(record.contains("iterations=" + Pbkdf2Sha256.MIN_ITERATIONS));
    }

    @Test
    public void unlockBeforeEnrolmentAndBadPinFormat() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = new OfflineAuthManager(storage, new FakeOuterWrap(), clock);
        assertEquals(OfflineAuthManager.UnlockStatus.NOT_ENROLLED, manager.unlock(TEST_PIN).status);
        manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        assertEquals(OfflineAuthManager.UnlockStatus.INVALID_PIN_FORMAT,
                manager.unlock("12345".toCharArray()).status);
        assertEquals(OfflineAuthManager.UnlockStatus.INVALID_PIN_FORMAT,
                manager.unlock("12345a".toCharArray()).status);
        try {
            manager.enrol("123".toCharArray(), "x", RoleCategory.STAFF, T0,
                    Pbkdf2Sha256.MIN_ITERATIONS);
            fail("short PIN enrolment must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void lockoutAfterFiveFailuresDoublesAndCaps() {
        assertEquals(0L, OfflineAuthManager.lockoutDurationMillis(4));
        assertEquals(60_000L, OfflineAuthManager.lockoutDurationMillis(5));
        assertEquals(120_000L, OfflineAuthManager.lockoutDurationMillis(6));
        assertEquals(240_000L, OfflineAuthManager.lockoutDurationMillis(7));
        assertEquals(480_000L, OfflineAuthManager.lockoutDurationMillis(8));
        assertEquals(960_000L, OfflineAuthManager.lockoutDurationMillis(9));
        assertEquals(1_920_000L, OfflineAuthManager.lockoutDurationMillis(10));
        assertEquals(3_600_000L, OfflineAuthManager.lockoutDurationMillis(11));
        assertEquals(3_600_000L, OfflineAuthManager.lockoutDurationMillis(50));
    }

    @Test
    public void lockoutPersistsAcrossManagerInstancesAndBlocksCorrectPin() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        for (int i = 0; i < 4; i++) {
            assertEquals(OfflineAuthManager.UnlockStatus.WRONG_PIN, manager.unlock(WRONG_PIN).status);
        }
        OfflineAuthManager.UnlockResult fifth = manager.unlock(WRONG_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, fifth.status);
        assertEquals(60_000L, fifth.lockoutRemainingMillis);

        // New instance over the same storage (process restart) stays locked.
        OfflineAuthManager restarted = new OfflineAuthManager(storage, new FakeOuterWrap(), clock);
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, restarted.unlock(TEST_PIN).status);

        clock.advance(59_000L);
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, restarted.unlock(TEST_PIN).status);
        clock.advance(1_000L);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, restarted.unlock(TEST_PIN).status);

        // Success reset the counter: one wrong PIN is just a wrong PIN again.
        assertEquals(OfflineAuthManager.UnlockStatus.WRONG_PIN, restarted.unlock(WRONG_PIN).status);
    }

    @Test
    public void furtherFailureAfterLockoutDoublesDuration() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        for (int i = 0; i < 5; i++) manager.unlock(WRONG_PIN);
        clock.advance(60_000L);
        OfflineAuthManager.UnlockResult sixth = manager.unlock(WRONG_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, sixth.status);
        assertEquals(120_000L, sixth.lockoutRemainingMillis);
    }

    @Test
    public void wallClockJumpForwardCannotShortenLockout() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        for (int i = 0; i < 5; i++) manager.unlock(WRONG_PIN);
        // Attacker moves wall clock a day forward; elapsed-realtime barely moves.
        clock.wall += DAY;
        clock.elapsed += 5_000L;
        OfflineAuthManager.UnlockResult result = manager.unlock(TEST_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, result.status);
        assertEquals(55_000L, result.lockoutRemainingMillis);
    }

    @Test
    public void wallClockJumpBackwardCannotShortenLockout() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        for (int i = 0; i < 5; i++) manager.unlock(WRONG_PIN);
        clock.wall -= DAY;
        clock.elapsed += 5_000L;
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, manager.unlock(TEST_PIN).status);
        // Even after the full elapsed duration, the floored wall deadline holds.
        clock.elapsed += 60_000L;
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, manager.unlock(TEST_PIN).status);
    }

    @Test
    public void lockoutSurvivesRebootViaWallDeadline() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 500_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        for (int i = 0; i < 5; i++) manager.unlock(WRONG_PIN);
        // Reboot: elapsed-realtime resets, wall clock advances 30 s.
        clock.elapsed = 2_000L;
        clock.wall += 30_000L;
        OfflineAuthManager.UnlockResult result = manager.unlock(TEST_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.LOCKED_OUT, result.status);
        assertEquals(30_000L, result.lockoutRemainingMillis);
        clock.wall += 30_000L;
        clock.elapsed += 30_000L;
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, manager.unlock(TEST_PIN).status);
    }

    @Test
    public void staffExpiryBoundaryThirtyDays() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        clock.wall = T0 + 30 * DAY - 1L;
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, manager.unlock(TEST_PIN).status);
        clock.wall = T0 + 30 * DAY;
        OfflineAuthManager.UnlockResult expired = manager.unlock(TEST_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.EXPIRED_REQUIRES_ONLINE, expired.status);
        assertNull(expired.dek());
        // Data/enrolment preserved, and online contact renews the window.
        assertTrue(manager.isEnrolled());
        assertTrue(manager.recordServerContact(clock.wall, null));
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, manager.unlock(TEST_PIN).status);
    }

    @Test
    public void parentStudentExpiryBoundaryFourteenDays() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.PARENT_STUDENT);
        clock.wall = T0 + 14 * DAY - 1L;
        OfflineAuthManager.UnlockResult ok = manager.unlock(TEST_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, ok.status);
        assertEquals(T0 + 14 * DAY, ok.authorisationExpiresAtMillis);
        clock.wall = T0 + 14 * DAY;
        assertEquals(OfflineAuthManager.UnlockStatus.EXPIRED_REQUIRES_ONLINE,
                manager.unlock(TEST_PIN).status);
    }

    @Test
    public void roleMappingFailsClosedToShorterWindow() {
        assertEquals(RoleCategory.STAFF, RoleCategory.fromRoleName("teacher"));
        assertEquals(RoleCategory.STAFF, RoleCategory.fromRoleName("School Admin"));
        assertEquals(RoleCategory.PARENT_STUDENT, RoleCategory.fromRoleName("parent"));
        assertEquals(RoleCategory.PARENT_STUDENT, RoleCategory.fromRoleName("student"));
        assertEquals(RoleCategory.PARENT_STUDENT, RoleCategory.fromRoleName("unknown-role"));
        assertEquals(RoleCategory.PARENT_STUDENT, RoleCategory.fromRoleName(null));
    }

    @Test
    public void clearSessionPreservesEnrolment() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, manager.unlock(TEST_PIN).status);
        assertTrue(manager.hasSession());
        manager.clearSession();
        assertFalse(manager.hasSession());
        assertTrue(manager.isEnrolled());
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, manager.unlock(TEST_PIN).status);
    }

    @Test
    public void tamperedRecordFailsClosed() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = enrolledManager(storage, clock, RoleCategory.STAFF);
        storage.put("offline_auth_record_v1", "not a record");
        assertEquals(OfflineAuthManager.UnlockStatus.CORRUPT_RECORD, manager.unlock(TEST_PIN).status);
    }

    @Test
    public void enrolAndReturnDekMatchesUnlockDek() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = new OfflineAuthManager(
                storage, new FakeOuterWrap(), clock);
        byte[] dek = manager.enrolAndReturnDek(TEST_PIN, "test-account-1",
                RoleCategory.STAFF, clock.wall, Pbkdf2Sha256.MIN_ITERATIONS);
        assertNotNull(dek);
        assertEquals(32, dek.length);
        OfflineAuthManager.UnlockResult result = manager.unlock(TEST_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, result.status);
        org.junit.Assert.assertArrayEquals(dek, result.dek());
    }

    @Test
    public void enrolWithExistingDekReusesThatDekAtUnlock() throws Exception {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock(T0, 10_000L);
        OfflineAuthManager manager = new OfflineAuthManager(
                storage, new FakeOuterWrap(), clock);
        byte[] existingDek = new byte[32];
        for (int i = 0; i < existingDek.length; i++) existingDek[i] = (byte) (i + 7);
        manager.enrolWithExistingDek(TEST_PIN, "test-account-1",
                RoleCategory.STAFF, clock.wall, Pbkdf2Sha256.MIN_ITERATIONS,
                existingDek);
        // Caller's array is not wiped by enrolment.
        assertEquals(7, existingDek[0]);
        OfflineAuthManager.UnlockResult result = manager.unlock(TEST_PIN);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, result.status);
        org.junit.Assert.assertArrayEquals(existingDek, result.dek());
    }

    @Test
    public void enrolWithExistingDekRejectsWrongLength() throws Exception {
        OfflineAuthManager manager = new OfflineAuthManager(
                new InMemoryOfflineAuthStorage(), new FakeOuterWrap(),
                new FakeClock(T0, 10_000L));
        try {
            manager.enrolWithExistingDek(TEST_PIN, "test-account-1",
                    RoleCategory.STAFF, T0, Pbkdf2Sha256.MIN_ITERATIONS,
                    new byte[16]);
            fail("16-byte DEK must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
