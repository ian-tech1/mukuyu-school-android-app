package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Native offline report-card PDF. FLAG-GATED AND INERT BY DEFAULT:
 * the flag defaults off, nothing routes to the report view while it is
 * off, and the repository refuses to generate while disabled. Turn it
 * on per device only after enrolment/bootstrap acceptance, so a PDF
 * is never produced from an incomplete replica and presented as the
 * school record. No offline-ready claim.
 */
public final class ReportFlags {
    public static final String PREFS = "mukuyu_report_flags";
    public static final String KEY_REPORT_PDF_ENABLED = "native_report_pdf_enabled";

    private final boolean reportPdfEnabled;

    public ReportFlags(boolean reportPdfEnabled) {
        this.reportPdfEnabled = reportPdfEnabled;
    }

    public static ReportFlags disabled() { return new ReportFlags(false); }

    public static ReportFlags fromContext(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new ReportFlags(prefs.getBoolean(KEY_REPORT_PDF_ENABLED, false));
    }

    public boolean reportPdfEnabled() { return reportPdfEnabled; }

    /**
     * Turn native report PDFs on for a device whose first sync has
     * verified READY (complete replica). Nothing enabled this flag
     * before, so report cards demanded internet forever.
     */
    public static void enableAfterSuccessfulEnrolment(Context context) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_REPORT_PDF_ENABLED, true).apply();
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
            boolean enrolled) {
        ReportFlags flags = fromContext(context);
        if (enrolled && !flags.reportPdfEnabled()) {
            enableAfterSuccessfulEnrolment(context);
            return new ReportFlags(true);
        }
        return flags;
    }
}
