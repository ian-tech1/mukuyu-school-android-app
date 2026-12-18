package com.mukuyujuniorschool.portal.offlineauth;

/**
 * Time source for lockout and expiry decisions.
 *
 * <p>Two clocks are required: wall-clock time (for authorisation expiry and
 * for lockout survival across reboot) and elapsed-realtime (monotonic since
 * boot, immune to wall-clock changes, so moving the device clock cannot
 * shorten a lockout within the same boot). See {@link AndroidAuthClock} for
 * the platform implementation and the unit tests for a fake.
 */
public interface AuthClock {
    long wallMillis();

    /** Monotonic milliseconds since boot, including sleep. */
    long elapsedRealtimeMillis();
}
