package com.mukuyujuniorschool.portal.shell;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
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
    private NativeShellActivity launchedActivity;

    @Before
    public void setUp() {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        // Isolate from ShellWiringInstrumentedTest (and vice versa):
        // no inherited tab routes, selection prefs or fake gateway.
        NativeShellActivity.setGatewayForTest(null);
        context.getSharedPreferences(ShellFlags.PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    @After
    public void tearDown() {
        if (launchedActivity != null && !launchedActivity.isDestroyed()) {
            final NativeShellActivity activity = launchedActivity;
            instrumentation.runOnMainSync(new Runnable() {
                @Override public void run() { activity.finish(); }
            });
            instrumentation.waitForIdleSync();
        }
        launchedActivity = null;
        NativeShellActivity.setGatewayForTest(null);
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
        launchedActivity = activity;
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
        launchedActivity = activity;
        instrumentation.waitForIdleSync();
        assertEquals("home", activity.selectedRouteKey());
        instrumentation.runOnMainSync(() -> activity.selectTab("marks", true));
        assertEquals("marks", activity.selectedRouteKey());
        // Report cards route native offline by default (no server
        // tab-route flags are ever written).
        instrumentation.runOnMainSync(() -> activity.selectTab("reports", true));
        assertEquals("reports", activity.selectedRouteKey());
        instrumentation.runOnMainSync(() -> activity.selectTab("marks", true));
        assertEquals("marks", activity.selectedRouteKey());
        // Parent-only tab is not selectable for a teacher.
        instrumentation.runOnMainSync(() -> activity.selectTab("results", true));
        assertEquals("marks", activity.selectedRouteKey());
        // tearDown finishes the activity on the main thread and drains
        // the main looper before clearing prefs/gateway state.
    }

    @Test
    public void overviewMatchesPortalLayoutAndMenuOpens() {
        setShellEnabled(true);
        Intent intent = new Intent(context, NativeShellActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(NativeShellActivity.EXTRA_ROLE, "super_admin");
        intent.putExtra(NativeShellActivity.EXTRA_ONLINE, false);
        NativeShellActivity activity = (NativeShellActivity)
                instrumentation.startActivitySync(intent);
        launchedActivity = activity;
        instrumentation.waitForIdleSync();
        List<String> texts = new ArrayList<String>();
        collectTexts(activity.getWindow().getDecorView(), texts);
        assertTrue(texts.contains("SCHOOL OVERVIEW"));
        assertTrue(texts.contains("Notifications"));
        assertTrue(texts.contains("Newsletters"));
        assertTrue(texts.contains("OVERVIEW WORKSPACE"));
        assertTrue(texts.contains("MUKUYU JUNIOR SCHOOL"));
        instrumentation.runOnMainSync(
                () -> activity.selectTab(ShellRoutes.MORE, true));
        instrumentation.waitForIdleSync();
        texts.clear();
        collectTexts(activity.getWindow().getDecorView(), texts);
        assertTrue(texts.contains("Menu"));
        assertTrue(texts.contains("Report cards"));
        assertTrue(texts.contains("School Services"));
    }

    private void collectTexts(View view, List<String> out) {
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null) out.add(text.toString());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectTexts(group.getChildAt(i), out);
            }
        }
    }
}
