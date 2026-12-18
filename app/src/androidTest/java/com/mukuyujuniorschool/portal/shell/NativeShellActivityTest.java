package com.mukuyujuniorschool.portal.shell;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A6 shell tests on the API 23 emulator: flag-off finishes immediately,
 * flag-on shows role-filtered navigation and tab selection survives.
 */
@RunWith(AndroidJUnit4.class)
public final class NativeShellActivityTest {
    private Context context;
    private Instrumentation instrumentation;

    @Before
    public void setUp() {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
    }

    @After
    public void tearDown() {
        context.getSharedPreferences(ShellFlags.PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    private void setShellEnabled(boolean enabled) {
        context.getSharedPreferences(ShellFlags.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(ShellFlags.KEY_SHELL_ENABLED, enabled).commit();
    }

    @Test
    public void flagOffFinishesImmediately() {
        setShellEnabled(false);
        Intent intent = new Intent(context, NativeShellActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        NativeShellActivity activity = (NativeShellActivity)
                instrumentation.startActivitySync(intent);
        instrumentation.waitForIdleSync();
        assertTrue(activity.isFinishing() || activity.isDestroyed());
    }

    @Test
    public void flagOnShowsShellAndSelectsTabs() {
        setShellEnabled(true);
        Intent intent = new Intent(context, NativeShellActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(NativeShellActivity.EXTRA_ROLE, "teacher");
        intent.putExtra(NativeShellActivity.EXTRA_ONLINE, false);
        NativeShellActivity activity = (NativeShellActivity)
                instrumentation.startActivitySync(intent);
        instrumentation.waitForIdleSync();
        assertEquals("home", activity.selectedRouteKey());
        instrumentation.runOnMainSync(() -> activity.selectTab("marks", true));
        assertEquals("marks", activity.selectedRouteKey());
        // Parent-only tab is not selectable for a teacher.
        instrumentation.runOnMainSync(() -> activity.selectTab("results", true));
        assertEquals("marks", activity.selectedRouteKey());
        activity.finish();
    }
}
