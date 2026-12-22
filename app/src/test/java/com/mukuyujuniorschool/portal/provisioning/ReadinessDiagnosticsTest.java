package com.mukuyujuniorschool.portal.provisioning;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The old single "bootstrap_incomplete" check hid which piece was
 * missing. Each cause now reports its own check and a plain-language
 * detail naming the next step.
 */
public final class ReadinessDiagnosticsTest {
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

    private List<String> checks(ReadinessVerifier.Inputs in) {
        List<String> failed = new ArrayList<String>();
        ReadinessVerifier.decide(in, failed);
        return failed;
    }

    @Test
    public void eachBootstrapCauseHasItsOwnCheck() {
        ReadinessVerifier.Inputs in = complete();
        in.bootstrapComplete = false;
        assertEquals("[bootstrap_not_complete]", checks(in).toString());

        in = complete();
        in.manifestPresent = false;
        in.manifestComplete = false;
        assertEquals("[manifest_missing]", checks(in).toString());

        in = complete();
        in.manifestComplete = false;
        assertEquals("[manifest_incomplete]", checks(in).toString());

        in = complete();
        in.cursorDurable = false;
        assertEquals("[cursor_not_durable]", checks(in).toString());

        in = complete();
        in.lastSyncPresent = false;
        assertEquals("[last_sync_missing]", checks(in).toString());

        // The stuck-download combination reports every missing piece,
        // never the old opaque single code.
        in = complete();
        in.bootstrapComplete = false;
        in.manifestComplete = false;
        in.lastSyncPresent = false;
        List<String> failed = checks(in);
        assertTrue(failed.contains("bootstrap_not_complete"));
        assertTrue(failed.contains("manifest_incomplete"));
        assertTrue(failed.contains("last_sync_missing"));
        assertFalse(failed.contains("bootstrap_incomplete"));
    }

    @Test
    public void detailNamesTheMissingPieceAndProgress() {
        ReadinessVerifier.ReadyReport report = new ReadinessVerifier.ReadyReport();
        report.state = ReadinessVerifier.ReadyState.BOOTSTRAP_INCOMPLETE;
        report.failedChecks.add("bootstrap_not_complete");
        report.expectedRows = 7618;
        report.localRows = 2500;
        String detail = report.detail();
        assertTrue(detail, detail.contains("has not finished"));
        assertTrue(detail, detail.contains("Check again"));
        assertTrue(detail, detail.contains("2500 of 7618"));
    }

    @Test
    public void partialScopeDetailNamesMissingTypesWithCounts() {
        ReadinessVerifier.Inputs in = complete();
        in.countsAgree = false;
        assertEquals("[partial_scope]", checks(in).toString());

        ReadinessVerifier.ReadyReport report = new ReadinessVerifier.ReadyReport();
        report.state = ReadinessVerifier.ReadyState.PARTIAL_SCOPE;
        report.failedChecks.add("partial_scope");
        report.scopeMismatches.add("guardian contacts 0 of 12");
        report.scopeMismatches.add("admission number settings 0 of 1");
        String detail = report.detail();
        assertTrue(detail, detail.contains("guardian contacts 0 of 12"));
        assertTrue(detail, detail.contains("admission number settings 0 of 1"));
        assertTrue(detail, detail.contains("repair"));
        assertFalse(detail, detail.contains("[["));
        assertFalse(detail, detail.contains("partial_scope"));
    }
}
