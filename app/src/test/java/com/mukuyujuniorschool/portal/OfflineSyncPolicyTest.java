package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class OfflineSyncPolicyTest {
    private static final long NOW = 1_796_990_400_000L;
    private static final long REFRESH_INTERVAL = 30L * 60L * 1000L;

    @Test
    public void enrolledDeviceDownloadsItsFirstSnapshotWithoutPendingEdits() {
        assertTrue(OfflineSyncPolicy.shouldSync(true, 0, null, NOW, REFRESH_INTERVAL));
    }

    @Test
    public void enrolledDeviceRefreshesAnOldSnapshotWithoutPendingEdits() {
        assertTrue(OfflineSyncPolicy.shouldSync(true, 0, "2026-12-11T11:29:59Z", NOW, REFRESH_INTERVAL));
    }

    @Test
    public void recentSnapshotDoesNotCauseAnUnnecessaryBackgroundDownload() {
        assertFalse(OfflineSyncPolicy.shouldSync(true, 0, "2026-12-11T11:45:00Z", NOW, REFRESH_INTERVAL));
    }

    @Test
    public void queuedChangesAlwaysTriggerSyncEvenWhenSnapshotIsRecent() {
        assertTrue(OfflineSyncPolicy.shouldSync(true, 1, "2026-12-11T11:59:59Z", NOW, REFRESH_INTERVAL));
    }

    @Test
    public void missingTokenNeverTriggersARequest() {
        assertFalse(OfflineSyncPolicy.shouldSync(false, 0, null, NOW, REFRESH_INTERVAL));
    }

    @Test
    public void invalidOrFutureSnapshotTimestampTriggersRefresh() {
        assertTrue(OfflineSyncPolicy.shouldSync(true, 0, "not-a-date", NOW, REFRESH_INTERVAL));
        assertTrue(OfflineSyncPolicy.shouldSync(true, 0, "2026-12-12T12:00:00Z", NOW, REFRESH_INTERVAL));
    }
}
