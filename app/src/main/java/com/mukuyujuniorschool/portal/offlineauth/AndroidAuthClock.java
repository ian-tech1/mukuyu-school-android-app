package com.mukuyujuniorschool.portal.offlineauth;

import android.os.SystemClock;

/** Platform {@link AuthClock}: wall clock plus elapsed-realtime. */
public final class AndroidAuthClock implements AuthClock {
    @Override
    public long wallMillis() {
        return System.currentTimeMillis();
    }

    @Override
    public long elapsedRealtimeMillis() {
        return SystemClock.elapsedRealtime();
    }
}
