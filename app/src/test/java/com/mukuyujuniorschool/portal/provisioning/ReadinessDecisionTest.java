package com.mukuyujuniorschool.portal.provisioning;

import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

/** READY is never reported on assertion: every gate must pass. */
public final class ReadinessDecisionTest {
    private ReadinessVerifier.Inputs complete() {
        ReadinessVerifier.Inputs in = new ReadinessVerifier.Inputs();
        in.enrolled = true;
        in.accountMatches = true;
        in.permissionSnapshotPresent = true;
        in.bootstrapComplete = true;
        in.manifestPresent = true;
        in.manifestComplete = true;
        in.countsAgree = true;
        in.referenceDataPresent = true;
        in.integrityOk = true;
        in.foreignKeysOk = true;
        in.verifierEnrolled = true;
        in.keyAvailable = true;
        in.grantInFuture = true;
        in.pinWindowInFuture = true;
        in.cursorDurable = true;
        in.lastSyncPresent = true;
        return in;
    }

    private ReadinessVerifier.ReadyState decide(ReadinessVerifier.Inputs in) {
        return ReadinessVerifier.decide(in, new ArrayList<String>());
    }

    @Test
    public void completeBootstrapIsReady() {
        assertEquals(ReadinessVerifier.ReadyState.READY, decide(complete()));
        ReadinessVerifier.Inputs pending = complete();
        pending.pending = 2;
        assertEquals(ReadinessVerifier.ReadyState.READY_WITH_PENDING, decide(pending));
        ReadinessVerifier.Inputs conflicts = complete();
        conflicts.conflicts = 1;
        assertEquals(ReadinessVerifier.ReadyState.READY_WITH_CONFLICTS, decide(conflicts));
    }

    @Test
    public void grantAndPinWindowBothRequired() {
        ReadinessVerifier.Inputs in = complete();
        in.pinWindowInFuture = false;
        assertEquals(ReadinessVerifier.ReadyState.AUTHORISATION_EXPIRED,
                decide(in));
        in = complete();
        in.grantInFuture = false;
        assertEquals(ReadinessVerifier.ReadyState.AUTHORISATION_EXPIRED,
                decide(in));
    }

    @Test
    public void partialOrUnverifiedStatesAreNeverReady() {
        ReadinessVerifier.Inputs in = complete();
        in.manifestComplete = false;
        assertEquals(ReadinessVerifier.ReadyState.BOOTSTRAP_INCOMPLETE, decide(in));

        in = complete();
        in.countsAgree = false;
        assertEquals(ReadinessVerifier.ReadyState.PARTIAL_SCOPE, decide(in));

        in = complete();
        in.unmappedScopeRows = true;
        assertEquals(ReadinessVerifier.ReadyState.PARTIAL_SCOPE, decide(in));

        in = complete();
        in.verifierEnrolled = false;
        assertEquals(ReadinessVerifier.ReadyState.BOOTSTRAP_INCOMPLETE, decide(in));

        in = complete();
        in.grantInFuture = false;
        assertEquals(ReadinessVerifier.ReadyState.AUTHORISATION_EXPIRED, decide(in));

        in = complete();
        in.integrityOk = false;
        assertEquals(ReadinessVerifier.ReadyState.DATABASE_ERROR, decide(in));

        in = complete();
        in.enrolled = false;
        assertEquals(ReadinessVerifier.ReadyState.NOT_ENROLLED, decide(in));
    }
}
