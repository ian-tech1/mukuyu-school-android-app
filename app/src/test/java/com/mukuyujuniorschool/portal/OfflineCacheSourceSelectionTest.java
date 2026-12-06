package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class OfflineCacheSourceSelectionTest {
    @Test
    public void authorizedWorkspaceWinsWhenPairedSnapshotIsMissing() {
        assertTrue(OfflineDataActivity.shouldPreferAuthorizedWorkspace(
            true, "2026-12-06T19:00:00Z", null));
    }

    @Test
    public void newerAuthorizedWorkspaceWinsOverOlderPairedSnapshot() {
        assertTrue(OfflineDataActivity.shouldPreferAuthorizedWorkspace(
            false, "2026-12-06T19:00:00Z", "2026-12-06T18:00:00Z"));
    }

    @Test
    public void newerPairedSnapshotRemainsPreferred() {
        assertFalse(OfflineDataActivity.shouldPreferAuthorizedWorkspace(
            false, "2026-12-06T18:00:00Z", "2026-12-06T19:00:00Z"));
    }

    @Test
    public void equalTimestampsKeepPairedSnapshotAsTheEditingDataset() {
        assertFalse(OfflineDataActivity.shouldPreferAuthorizedWorkspace(
            false, "2026-12-06T19:00:00Z", "2026-12-06T19:00:00Z"));
    }

    @Test
    public void absentAuthorizedTimestampNeverReplacesExistingPairedSnapshot() {
        assertFalse(OfflineDataActivity.shouldPreferAuthorizedWorkspace(
            false, null, "2026-12-06T19:00:00Z"));
        assertFalse(OfflineDataActivity.shouldPreferAuthorizedWorkspace(
            false, " ", "2026-12-06T19:00:00Z"));
    }
}
