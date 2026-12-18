package com.mukuyujuniorschool.portal.sync;

/**
 * Seam for the enrolled device token. The token is stored wrapped
 * (device_enrolment.token_cipher) and unwrapped with key material owned
 * by offline auth (A4) / provisioning (A7); the sync engine never sees
 * storage details and never logs the token. Until provisioning wires a
 * real provider, the default provider returns null and sync is a no-op
 * that preserves all local work.
 */
public interface DeviceTokenProvider {
    /** Account id the device is enrolled for, or null when not enrolled. */
    String accountIdOrNull();

    /** School id for row scoping (single-school deployment). */
    String schoolId();

    /** Unwrapped device token, or null when unavailable/locked. */
    String deviceTokenOrNull();

    /** Called on DEVICE_TOKEN_INVALID: clear session token, keep outbox. */
    void onTokenInvalid();
}
