package com.mukuyujuniorschool.portal.offlineauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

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
