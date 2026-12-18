package com.mukuyujuniorschool.portal.reports;

/**
 * The records needed for a truthful report card are not on this device
 * (or not for the explicitly selected period). Callers must surface the
 * message and must NOT fall back to a partial or "latest period" PDF:
 * an incomplete report presented as complete is worse than no report.
 */
public final class ReportUnavailableException extends Exception {
    public ReportUnavailableException(String message) {
        super(message);
    }
}
