package com.mukuyujuniorschool.portal.offlineauth;

import static org.junit.Assert.assertEquals;

import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager.VerifierStatus;
import java.security.GeneralSecurityException;
import org.junit.Test;

/**
 * Readiness must depend on the real production PIN verifier, not a
 * Room marker. Fake values only.
 */
public final class VerifierStatusTest {

    private static final char[] TEST_PIN = "135790".toCharArray();
    private static final long T0 = 1_796_990_400_000L;
    private static final String RECORD_KEY = "offline_auth_record_v1";

    private static final class FakeClock implements AuthClock {
        @Override public long wallMillis() { return T0; }
        @Override public long elapsedRealtimeMillis() { return 0L; }
    }

    private static final class FakeOuterWrap implements OuterWrap {
        private final boolean failUnwrap;
        FakeOuterWrap(boolean failUnwrap) { this.failUnwrap = failUnwrap; }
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
            if (failUnwrap || wrapped == null || wrapped.length < 1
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
                                        boolean failUnwrap) throws Exception {
        OfflineAuthManager manager = new OfflineAuthManager(
                storage, new FakeOuterWrap(false), new FakeClock());
        manager.enrol(TEST_PIN, "test-account-1", RoleCategory.STAFF,
                T0, Pbkdf2Sha256.MIN_ITERATIONS);
        if (!failUnwrap) return manager;
        return new OfflineAuthManager(
                storage, new FakeOuterWrap(true), new FakeClock());
    }

    @Test
    public void missingVerifierIsNotReady() {
        OfflineAuthManager manager = new OfflineAuthManager(
                new InMemoryOfflineAuthStorage(),
                new FakeOuterWrap(false), new FakeClock());
        assertEquals(VerifierStatus.MISSING,
                manager.verifierStatus("test-account-1"));
    }

    @Test
    public void corruptVerifierFailsClosed() {
        InMemoryOfflineAuthStorage storage = new InMemoryOfflineAuthStorage();
        storage.put(RECORD_KEY, "not-a-verifier");
        OfflineAuthManager manager = new OfflineAuthManager(
                storage, new FakeOuterWrap(false), new FakeClock());
        assertEquals(VerifierStatus.CORRUPT,
                manager.verifierStatus("test-account-1"));
    }

    @Test
    public void accountMismatchFailsClosed() throws Exception {
        OfflineAuthManager manager =
                enrolled(new InMemoryOfflineAuthStorage(), false);
        assertEquals(VerifierStatus.ACCOUNT_MISMATCH,
                manager.verifierStatus("someone-else"));
        assertEquals(VerifierStatus.ACCOUNT_MISMATCH,
                manager.verifierStatus(null));
    }

    @Test
    public void validProductionFormatVerifierPasses() throws Exception {
        OfflineAuthManager manager =
                enrolled(new InMemoryOfflineAuthStorage(), false);
        assertEquals(VerifierStatus.VALID,
                manager.verifierStatus("test-account-1"));
    }

    @Test
    public void unavailableKeyWrapFailsClosed() throws Exception {
        OfflineAuthManager manager =
                enrolled(new InMemoryOfflineAuthStorage(), true);
        assertEquals(VerifierStatus.KEY_UNAVAILABLE,
                manager.verifierStatus("test-account-1"));
    }
}
