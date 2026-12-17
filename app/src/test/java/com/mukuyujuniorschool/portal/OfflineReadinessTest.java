package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertFalse;

public final class OfflineReadinessTest {
    @Test
    public void rejectsMissingWorkspaceEnvelopeInsteadOfRoutingToNativePortal() {
        assertFalse(OfflineReadiness.isUsableAuthorizedWorkspace(null));
        assertFalse(OfflineReadiness.isUsableAuthorizedWorkspace("{}"));
        assertFalse(OfflineReadiness.isUsableAuthorizedWorkspace(
            "{\"actorId\":\"actor-1\",\"workspace\":{},\"offlineSnapshot\":{}}"));
    }
}
