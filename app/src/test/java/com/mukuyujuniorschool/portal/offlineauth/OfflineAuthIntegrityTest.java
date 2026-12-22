package com.mukuyujuniorschool.portal.offlineauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager.UnlockStatus;
import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager.VerifierStatus;
import java.security.GeneralSecurityException;
import org.junit.Test;

/**
 * Record integrity: tampered plaintext fields and legacy records
 * without the wrapped digest are CORRUPT, never unlock, and never
 * count toward lockout. Fake values only.
 */
public final class OfflineAuthIntegrityTest {
    private static final char[] PIN = "135790".toCharArray();
    private static final long T0 = 1_796_990_400_000L;
    private static final String RECORD_KEY = "offline_auth_record_v1";

    private static final class FakeClock implements AuthClock {
        long wall = T0;
        @Override public long wallMillis() { return wall; }
        @Override public long elapsedRealtimeMillis() { return 0L; }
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
            if (wrapped == null || wrapped.length < 1
                    || wrapped[0] != 0x5a) {
                throw new GeneralSecurityException("key unavailable");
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
        OfflineAuthManager manager = new OfflineAuthManager(
                storage, new FakeOuterWrap(), clock);
        manager.enrol(PIN, "test-account-1", RoleCategory.STAFF, T0,
                Pbkdf2Sha256.MIN_ITERATIONS);
        return manager;
    }

    @Test
    public void tamperedLastContactIsCorruptWithoutLockout()
            throws Exception {
        InMemoryOfflineAuthStorage storage =
                new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock();
        OfflineAuthManager manager = enrolled(storage, clock);
        assertEquals(VerifierStatus.VALID,
                manager.verifierStatus("test-account-1"));
        String record = storage.get(RECORD_KEY);
        // Extend the authorisation window by editing plaintext.
        storage.put(RECORD_KEY, record.replace(
                "lastServerContactMillis=" + T0,
                "lastServerContactMillis=" + (T0 + 999999999L)));
        assertEquals(VerifierStatus.CORRUPT,
                manager.verifierStatus("test-account-1"));
        assertEquals(UnlockStatus.CORRUPT_RECORD,
                manager.unlock(PIN).status);
        assertNull(manager.enrolledAccountIdOrNull());
        // No lockout was recorded for corruption.
        assertEquals(0L, manager.currentLockoutRemainingMillis());
    }

    @Test
    public void tamperedLockoutFieldsAreCorruptAndCannotClearLockout()
            throws Exception {
        String[][] mutations = {
            {"consecutiveFailures=0", "consecutiveFailures=1"},
            {"lockoutUntilWallMillis=0", "lockoutUntilWallMillis=60000"},
            {"lockoutAnchorElapsedMillis=-1", "lockoutAnchorElapsedMillis=0"},
            {"lockoutDurationMillis=0", "lockoutDurationMillis=60000"},
            {"lastObservedWallMillis=" + T0,
                    "lastObservedWallMillis=" + (T0 + 1L)}
        };
        for (String[] mutation : mutations) {
            InMemoryOfflineAuthStorage storage =
                    new InMemoryOfflineAuthStorage();
            FakeClock clock = new FakeClock();
            OfflineAuthManager manager = enrolled(storage, clock);
            String original = storage.get(RECORD_KEY);
            String altered = original.replace(mutation[0], mutation[1]);
            assertTrue("test mutation must change a stored field",
                    !original.equals(altered));
            storage.put(RECORD_KEY, altered);
            assertEquals(VerifierStatus.CORRUPT,
                    manager.verifierStatus("test-account-1"));
            assertEquals(UnlockStatus.CORRUPT_RECORD,
                    manager.unlock(PIN).status);
            assertEquals(0L, manager.currentLockoutRemainingMillis());
        }

        InMemoryOfflineAuthStorage lockedStorage =
                new InMemoryOfflineAuthStorage();
        FakeClock lockedClock = new FakeClock();
        OfflineAuthManager lockedManager = enrolled(lockedStorage, lockedClock);
        for (int i = 0; i < 5; i++) {
            lockedManager.unlock("000000".toCharArray());
        }
        String locked = lockedStorage.get(RECORD_KEY);
        String cleared = locked
                .replace("consecutiveFailures=5", "consecutiveFailures=0")
                .replace("lockoutUntilWallMillis=" + (T0 + 60_000L),
                        "lockoutUntilWallMillis=0")
                .replace("lockoutAnchorElapsedMillis=0",
                        "lockoutAnchorElapsedMillis=-1")
                .replace("lockoutDurationMillis=60000",
                        "lockoutDurationMillis=0");
        assertTrue("clearing the lockout must alter persisted fields",
                !locked.equals(cleared));
        lockedStorage.put(RECORD_KEY, cleared);
        assertEquals(UnlockStatus.CORRUPT_RECORD,
                lockedManager.unlock(PIN).status);
    }

    @Test
    public void legacyRecordWithoutDigestMustReenrol() throws Exception {
        InMemoryOfflineAuthStorage storage =
                new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock();
        OfflineAuthManager manager = enrolled(storage, clock);
        StringBuilder legacy = new StringBuilder();
        for (String line : storage.get(RECORD_KEY).split("\n")) {
            if (!line.startsWith("integrity=")) {
                legacy.append(line).append("\n");
            }
        }
        storage.put(RECORD_KEY, legacy.toString());
        assertEquals(VerifierStatus.CORRUPT,
                manager.verifierStatus("test-account-1"));
        assertEquals(UnlockStatus.CORRUPT_RECORD,
                manager.unlock(PIN).status);
        assertNull(manager.enrolledAccountIdOrNull());
    }

    @Test
    public void renewalResealsAndExtendsWindow() throws Exception {
        InMemoryOfflineAuthStorage storage =
                new InMemoryOfflineAuthStorage();
        FakeClock clock = new FakeClock();
        OfflineAuthManager manager = enrolled(storage, clock);
        long later = T0 + 10L * 24L * 60L * 60L * 1000L;
        clock.wall = later;
        assertEquals(true, manager.recordServerContact(
                "test-account-1", later, RoleCategory.STAFF));
        assertEquals(VerifierStatus.VALID,
                manager.verifierStatus("test-account-1"));
        assertEquals(later + RoleCategory.STAFF.windowMillis(),
                manager.authorisationExpiresAtMillis("test-account-1"));
        assertEquals(UnlockStatus.SUCCESS, manager.unlock(PIN).status);
        // Wrong account cannot renew.
        assertEquals(false, manager.recordServerContact(
                "someone-else", later, RoleCategory.STAFF));
    }
}
