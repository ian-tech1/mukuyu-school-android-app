package com.mukuyujuniorschool.portal.reports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Report PDF flag is account-scoped, never device-global. */
public final class ReportFlagsTest {
    @Test public void keyIsStablePerAccountAndDiffersAcrossAccounts() {
        String a = ReportFlags.keyForAccount("account-a");
        assertEquals(a, ReportFlags.keyForAccount("account-a"));
        assertEquals(a, ReportFlags.keyForAccount("  account-a  "));
        assertNotEquals(a, ReportFlags.keyForAccount("account-b"));
        assertNotEquals(ReportFlags.KEY_REPORT_PDF_ENABLED, a);
    }

    @Test public void keyDoesNotContainRawAccountId() {
        String key = ReportFlags.keyForAccount("learner-parent@example");
        assertFalse(key.contains("learner-parent"));
        assertFalse(key.contains("@"));
        assertTrue(key.startsWith("native_report_pdf_enabled_"));
    }

    @Test public void legacyMigrationOnlyForReadyEnrolledAccount() {
        // Enrolled account keeps access after the flag migration.
        assertTrue(ReportFlags.shouldEnableForEnrolledAccount(
                true, "account-a", "account-a"));
        assertTrue(ReportFlags.shouldEnableForEnrolledAccount(
                true, " account-a ", "account-a"));
        // A different account never inherits the legacy flag.
        assertFalse(ReportFlags.shouldEnableForEnrolledAccount(
                true, "account-a", "account-b"));
        // Not READY, or unknown account: no migration.
        assertFalse(ReportFlags.shouldEnableForEnrolledAccount(
                false, "account-a", "account-a"));
        assertFalse(ReportFlags.shouldEnableForEnrolledAccount(
                true, null, "account-a"));
        assertFalse(ReportFlags.shouldEnableForEnrolledAccount(
                true, "account-a", null));
        assertFalse(ReportFlags.shouldEnableForEnrolledAccount(
                true, "  ", "  "));
    }

    @Test public void blankAccountHasNoKeyAndStaysDisabled() {
        assertNull(ReportFlags.keyForAccount(null));
        assertNull(ReportFlags.keyForAccount(""));
        assertNull(ReportFlags.keyForAccount("   "));
        assertFalse(ReportFlags.fromContext(null, "account-a")
                .reportPdfEnabled());
        assertFalse(ReportFlags.disabled().reportPdfEnabled());
    }
}
