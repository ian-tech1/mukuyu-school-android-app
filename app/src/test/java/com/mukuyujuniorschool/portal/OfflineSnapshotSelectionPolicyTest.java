package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class OfflineSnapshotSelectionPolicyTest {
    @Test
    public void newerSnapshotForTheSameActorIsSelected() {
        assertTrue(OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(
            true, "2026-12-11T12:30:00Z", "2026-12-11T12:00:00Z"));
    }

    @Test
    public void otherActorSnapshotIsNeverSelected() {
        assertFalse(OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(
            false, "2026-12-11T12:30:00Z", "2026-12-11T12:00:00Z"));
    }

    @Test
    public void olderOrSameAgeSnapshotDoesNotOverrideWorkspace() {
        assertFalse(OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(
            true, "2026-12-11T11:59:59Z", "2026-12-11T12:00:00Z"));
        assertFalse(OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(
            true, "2026-12-11T12:00:00Z", "2026-12-11T12:00:00Z"));
    }

    @Test
    public void missingWorkspaceTimeAllowsVerifiedSnapshotButInvalidTimeDoesNot() {
        assertTrue(OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(
            true, "2026-12-11T12:00:00Z", null));
        assertFalse(OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(
            true, "not-a-date", null));
        assertFalse(OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(
            true, "2026-12-11T12:00:00Z", "invalid"));
    }
}
