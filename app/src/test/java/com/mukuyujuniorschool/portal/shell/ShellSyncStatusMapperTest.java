package com.mukuyujuniorschool.portal.shell;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Header honesty: pending/conflict/blocked/not-enrolled states must
 * never collapse into "Synced". SyncStatus has a package-private
 * constructor in the sync package, so these tests drive the mapper
 * through its null/status-count surface and the formatter contract;
 * full phase coverage runs in instrumentation against a real database
 * (OfflineAcceptanceInstrumentedTest).
 */
public final class ShellSyncStatusMapperTest {
    @Test
    public void nullStatusIsNotSetUpNeverSynced() {
        assertEquals(SyncStatusFormatter.State.NOT_SET_UP,
                ShellSyncStatusMapper.stateFor(null, true));
        assertEquals(SyncStatusFormatter.State.NOT_SET_UP,
                ShellSyncStatusMapper.stateFor(null, false));
        assertEquals(0, ShellSyncStatusMapper.pendingCount(null));
        assertEquals(0, ShellSyncStatusMapper.conflictCount(null));
        assertEquals(0, ShellSyncStatusMapper.blockedCount(null));
        assertNull(ShellSyncStatusMapper.lastSyncEpochMs(null));
    }

    @Test
    public void zoomClampMatchesDesignRange() {
        assertEquals(0.8f, ShellFlags.clampZoom(0.5f), 0.001f);
        assertEquals(1.6f, ShellFlags.clampZoom(2.0f), 0.001f);
        assertEquals(1.0f, ShellFlags.clampZoom(Float.NaN), 0.001f);
        assertEquals(1.2f, ShellFlags.clampZoom(1.2f), 0.001f);
    }

    @Test
    public void pendingHeadlineCountsWaitingChanges() {
        // The exact text the header shows for the mapper's PENDING state.
        assertEquals("◐ 1 change waiting to sync",
                SyncStatusFormatter.headline(
                        SyncStatusFormatter.State.PENDING, 1, 0, 0));
        assertEquals("⚠ 2 conflicts need review",
                SyncStatusFormatter.headline(
                        SyncStatusFormatter.State.CONFLICTS, 0, 2, 0));
    }
}
