package com.mukuyujuniorschool.portal.sync;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Background sync must only run for the account that owns
 * provisioning state / the offline PIN: while a second account's
 * setup is mid-flight (enrolment stored, PIN/state still the
 * previous account) the worker no-ops instead of syncing the new
 * account behind the old account's PIN.
 */
public final class NativeSyncWorkerOwnerTest {
    @Test
    public void matchingOwnersAllowSync() {
        assertTrue(NativeSyncWorker.accountMatchesOwner(
                "usr_a", "usr_a", "usr_a"));
        // Legacy rows with neither owner recorded do not block.
        assertTrue(NativeSyncWorker.accountMatchesOwner(
                "usr_a", null, null));
        assertTrue(NativeSyncWorker.accountMatchesOwner(
                "usr_a", "usr_a", null));
        assertTrue(NativeSyncWorker.accountMatchesOwner(
                "usr_a", null, "usr_a"));
    }

    @Test
    public void differentRecordedOwnerBlocksSync() {
        assertFalse(NativeSyncWorker.accountMatchesOwner(
                "usr_b", "usr_a", "usr_a"));
        assertFalse(NativeSyncWorker.accountMatchesOwner(
                "usr_b", "usr_b", "usr_a"));
        assertFalse(NativeSyncWorker.accountMatchesOwner(
                "usr_b", "usr_a", "usr_b"));
        assertFalse(NativeSyncWorker.accountMatchesOwner(
                null, "usr_a", "usr_a"));
    }
}
