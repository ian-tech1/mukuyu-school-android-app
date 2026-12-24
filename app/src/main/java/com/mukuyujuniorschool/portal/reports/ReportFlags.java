package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Native offline report-card PDF. FLAG-GATED AND INERT BY DEFAULT:
 * the flag defaults off, nothing routes to the report view while it
 * is off, and the repository refuses to generate while disabled.
 * Turn it on per account only after that account's enrolment /
 * bootstrap acceptance, so a PDF is never produced from an
 * incomplete replica and presented as the school record, and one
 * account's enrolment never enables reports for another account
 * that later uses this device. No offline-ready claim.
 *
 * <p>The stored key is a SHA-256 hash of the account id, so the
 * raw account identifier is not written to preferences. The old
 * device-global key is deliberately not honoured: it cannot prove
 * which account earned it. It is removed when an account-scoped
 * flag is enabled (enrolment / readiness re-check), which is the
 * safe migration path for devices enabled before this change.
 */
public final class ReportFlags {
    public static final String PREFS = "mukuyu_report_flags";
    /** Legacy device-global key; read by nobody, removed on enable. */
    public static final String KEY_REPORT_PDF_ENABLED =
            "native_report_pdf_enabled";
    private static final String KEY_PREFIX = "native_report_pdf_enabled_";

    private final boolean reportPdfEnabled;

    public ReportFlags(boolean reportPdfEnabled) {
        this.reportPdfEnabled = reportPdfEnabled;
    }

    public static ReportFlags disabled() { return new ReportFlags(false); }

    /** Account-scoped flag; unknown/blank account is always off. */
    public static ReportFlags fromContext(Context context,
                                          String accountId) {
        String key = keyForAccount(accountId);
        if (context == null || key == null) return disabled();
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new ReportFlags(prefs.getBoolean(key, false));
    }

    public boolean reportPdfEnabled() { return reportPdfEnabled; }

    /**
     * Legacy-flag migration gate: a device enrolled before the
     * account-scoped key existed holds only the device-global key,
     * which fromContext deliberately ignores. Access is restored
     * (by writing the account key) only when provisioning is READY
     * for this exact account, so the enrolled account keeps report
     * access on direct shell entry while a different account that
     * later uses the device never inherits it.
     */
    public static boolean shouldEnableForEnrolledAccount(boolean ready,
                                                  String enrolledAccountId,
                                                  String currentAccountId) {
        return ready
                && enrolledAccountId != null
                && currentAccountId != null
                && !enrolledAccountId.trim().isEmpty()
                && enrolledAccountId.trim()
                        .equals(currentAccountId.trim());
    }

    /**
     * Turn native report PDFs on for the account whose first sync
     * has verified READY (complete replica). Nothing enabled this
     * flag before, so report cards demanded internet forever.
     */
    public static void enableAfterSuccessfulEnrolment(Context context,
                                                      String accountId) {
        String key = keyForAccount(accountId);
        if (context == null || key == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(key, true)
                .remove(KEY_REPORT_PDF_ENABLED)
                .apply();
    }

    /** Hashed preference key for an account, or null if unusable. */
    static String keyForAccount(String accountId) {
        if (accountId == null || accountId.trim().isEmpty()) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    accountId.trim().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(KEY_PREFIX);
            for (byte value : digest) {
                hex.append(Character.forDigit((value >> 4) & 0xF, 16));
                hex.append(Character.forDigit(value & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception unavailable) {
            // No SHA-256, no flag: fail closed rather than fall
            // back to a device-global or raw-account key.
            return null;
        }
    }

    /**
     * Self-heal for devices that enrolled before the flag was wired
     * (or reached READY through auto-init, which never runs the
     * setup screen): an enrolled shell account means a verified
     * bootstrap already completed, so report PDFs may generate from
     * the replica. Without this, report cards demanded internet
     * forever on exactly the devices offline mode was set up on.
     * Role scoping is still enforced by ReportRepository.
     */
    public static ReportFlags forEnrolledDevice(Context context,
            boolean enrolled, String accountId) {
        ReportFlags flags = fromContext(context, accountId);
        if (enrolled && !flags.reportPdfEnabled()
                && keyForAccount(accountId) != null) {
            enableAfterSuccessfulEnrolment(context, accountId);
            return new ReportFlags(true);
        }
        return flags;
    }
}
