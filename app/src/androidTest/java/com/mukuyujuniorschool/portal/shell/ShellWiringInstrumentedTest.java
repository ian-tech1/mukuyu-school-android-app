package com.mukuyujuniorschool.portal.shell;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.attendance.AttendanceRepository;
import com.mukuyujuniorschool.portal.learners.LearnerFlags;
import com.mukuyujuniorschool.portal.reports.ReportFlags;
import com.mukuyujuniorschool.portal.conflicts.ConflictResolver;
import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.provisioning.ReadinessVerifier;
import com.mukuyujuniorschool.portal.structured.ClassSheetRow;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.sync.SyncStatus;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Shell wiring on the API 23 emulator with a fake gateway (no real
 * database, no network, no credentials): native routing to marks,
 * attendance, learners, reports, sync centre, conflicts and
 * first-sync; selection flows populate from gateway options; role
 * filtering still blocks staff tabs for parents; flag-off finishes.
 */
@RunWith(AndroidJUnit4.class)
public final class ShellWiringInstrumentedTest {
    private Context context;
    private Instrumentation instrumentation;
    private FakeGateway gateway;
    private NativeShellActivity launchedActivity;

    static final class FakeGateway implements ShellDataGateway {
        int marksSaves;
        int registerSaves;

        private List<Option> options(String... pairs) {
            List<Option> out = new ArrayList<Option>();
            for (int i = 0; i < pairs.length; i += 2) {
                out.add(new Option(pairs[i], pairs[i + 1]));
            }
            return out;
        }

        @Override public void loadStructure(Callback<Structure> callback) {
            Structure structure = new Structure();
            structure.grades = options("g1", "Grade 7");
            structure.subjects = options("s1", "Mathematics");
            structure.exams = options("e1", "Midterm");
            structure.years = options("y1", "2026");
            structure.terms = options("t1", "Term 1");
            structure.defaultYearId = "y1";
            structure.defaultTermId = "t1";
            structure.defaultExamId = "e1";
            callback.onResult(structure);
        }

        @Override public void loadStreams(String gradeId,
                                          Callback<List<Option>> callback) {
            callback.onResult(options("st1", "East"));
        }

        @Override public void loadLearners(String gradeId, String streamId,
                                           Callback<List<Option>> callback) {
            callback.onResult(options("l1", "Amina Test (MKS-1)",
                    "l2", "Baraka Test (MKS-2)"));
        }

        @Override public void searchLearners(String query,
                                             Callback<List<Option>> callback) {
            callback.onResult(options("l1", "Amina Test (MKS-1)"));
        }

        @Override public void loadPreviousCat(ShellSelection selection,
                                              Callback<PreviousCat> callback) {
            callback.onResult(new PreviousCat());
        }
        @Override public void loadMarksSheet(ShellSelection selection,
                                             Callback<MarksSheet> callback) {
            MarksSheet sheet = new MarksSheet();
            ClassSheetRow row = new ClassSheetRow();
            row.learnerId = "l1";
            row.fullName = "Amina Test";
            row.admissionNumber = "MKS-1";
            row.score = 74.0;
            sheet.rows = Collections.singletonList(row);
            sheet.bands = MarksCalculator.SEEDED_BANDS;
            callback.onResult(sheet);
        }

        @Override public void saveMarks(ShellSelection selection,
                                        List<MarksRepository.Entry> entries,
                                        Callback<MarksRepository.SaveResult> callback) {
            marksSaves++;
            MarksRepository.SaveResult result = new MarksRepository.SaveResult();
            result.saved = entries.size();
            callback.onResult(result);
        }

        @Override public void loadRemarks(ShellSelection selection,
                                          Callback<java.util.Map<String, String>> callback) {
            callback.onResult(new java.util.HashMap<String, String>());
        }

        @Override public void saveRemarks(ShellSelection selection,
                                          java.util.Map<String, String> remarks,
                                          Callback<MarksRepository.RemarkResult> callback) {
            MarksRepository.RemarkResult result =
                    new MarksRepository.RemarkResult();
            result.saved = remarks.size();
            callback.onResult(result);
        }

        @Override public void loadMerit(ShellSelection selection,
                                        Callback<List<MarksCalculator.LearnerResult>> callback) {
            callback.onResult(Collections.<MarksCalculator.LearnerResult>emptyList());
        }

        @Override public void loadRegister(ShellSelection selection,
                                           Callback<List<AttendanceRepository.RegisterRow>> callback) {
            AttendanceRepository.RegisterRow row =
                    new AttendanceRepository.RegisterRow();
            row.learnerId = "l1";
            row.fullName = "Amina Test";
            row.admissionNumber = "MKS-1";
            row.status = "present";
            callback.onResult(Collections.singletonList(row));
        }

        @Override public void saveRegister(ShellSelection selection,
                                           Map<String, String> entries,
                                           Callback<AttendanceRepository.SaveResult> callback) {
            registerSaves++;
            AttendanceRepository.SaveResult result =
                    new AttendanceRepository.SaveResult();
            result.saved = entries.size();
            callback.onResult(result);
        }

        @Override public void loadSyncStatus(Callback<SyncStatus> callback) {
            // Null status must render as not-set-up, never synced.
            callback.onResult(null);
        }

        @Override public void loadSyncCentre(Callback<SyncCentreData> callback) {
            SyncCentreData data = new SyncCentreData();
            data.counts = new ConflictResolver.Counts();
            data.counts.pending = 2;
            data.conflicts = Collections.emptyList();
            data.status = null;
            callback.onResult(data);
        }

        @Override public void retryFailed(Callback<Integer> callback) {
            callback.onResult(0);
        }

        @Override public void resolveConflict(ConflictEntity conflict, boolean keepMine,
                                              Callback<Boolean> callback) {
            callback.onResult(Boolean.TRUE);
        }

        @Override public void loadDashboard(Callback<DashboardData> callback) {
            DashboardData data = new DashboardData();
            data.learnerCount = 2;
            data.gradeCount = 1;
            data.status = null;
            data.readiness = new ReadinessVerifier.ReadyReport();
            callback.onResult(data);
        }

        @Override public void loadReadiness(
                Callback<ReadinessVerifier.ReadyReport> callback) {
            ReadinessVerifier.ReadyReport report =
                    new ReadinessVerifier.ReadyReport();
            report.state = ReadinessVerifier.ReadyState.READY;
            report.role = "super_admin";
            callback.onResult(report);
        }

        @Override public void loadDatabase(Callback<MukuyuNativeDatabase> callback) {
            callback.onError("No database in fake gateway.");
        }

        @Override public void runBackground(Runnable work, Callback<Boolean> callback) {
            work.run();
            callback.onResult(Boolean.TRUE);
        }

        @Override public void close() { }
    }

    @Before
    public void setUp() {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        gateway = new FakeGateway();
        clearFlagPrefs();
    }

    @After
    public void tearDown() {
        // Finish and drain the activity BEFORE clearing the test gateway
        // and flag prefs. Clearing them first left a still-live activity
        // able to resume/destroy (and posted Spinner callbacks able to
        // persist selection prefs) after this test had ended, leaking
        // shell state into whichever instrumented test ran next.
        finishActivity(launchedActivity);
        launchedActivity = null;
        NativeShellActivity.setGatewayForTest(null);
        clearFlagPrefs();
    }

    private void clearFlagPrefs() {
        // The learners/reports modules read their own flag prefs; clear
        // them too so this test's read-only/message surfaces do not
        // depend on state left by an earlier test or run.
        context.getSharedPreferences(ShellFlags.PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit();
        context.getSharedPreferences(LearnerFlags.PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit();
        context.getSharedPreferences(ReportFlags.PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    private void finishActivity(final NativeShellActivity activity) {
        if (activity == null || activity.isDestroyed()) return;
        instrumentation.runOnMainSync(new Runnable() {
            @Override public void run() { activity.finish(); }
        });
        instrumentation.waitForIdleSync();
    }

    private NativeShellActivity launch(String role, boolean shellEnabled) {
        context.getSharedPreferences(ShellFlags.PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(ShellFlags.KEY_SHELL_ENABLED, shellEnabled)
                .putString(ShellFlags.KEY_TAB_ROUTES_JSON,
                        "{\"home\":\"native\",\"marks\":\"native\","
                                + "\"services\":\"native\",\"learners\":\"native\","
                                + "\"reports\":\"native\",\"settings\":\"native\"}")
                .commit();
        NativeShellActivity.setGatewayForTest(gateway);
        Intent intent = new Intent(context, NativeShellActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(NativeShellActivity.EXTRA_ROLE, role);
        intent.putExtra(NativeShellActivity.EXTRA_ONLINE, false);
        intent.putExtra(NativeShellActivity.EXTRA_ACCOUNT_ID, "usr_test_teacher");
        NativeShellActivity activity = (NativeShellActivity)
                instrumentation.startActivitySync(intent);
        launchedActivity = activity;
        instrumentation.waitForIdleSync();
        return activity;
    }

    @Test
    public void flagOffFinishesImmediately() {
        NativeShellActivity activity = launch("teacher", false);
        assertTrue(activity.isFinishing() || activity.isDestroyed());
    }

    @Test
    public void nativeRoutesAndSelectionFlow() {
        NativeShellActivity activity = launch("teacher", true);
        assertEquals("home", activity.selectedRouteKey());

        instrumentation.runOnMainSync(() -> activity.selectRoute("marks", true));
        instrumentation.waitForIdleSync();
        assertEquals("marks", activity.selectedRouteKey());
        // Selection pickers populated defaults from the gateway.
        assertEquals("g1", activity.selection().gradeId);
        assertEquals("st1", activity.selection().streamId);
        assertEquals("s1", activity.selection().subjectId);
        assertEquals("e1", activity.selection().examId);
        assertTrue(activity.selection().completeForMarks());

        for (String route : Arrays.asList(
                ShellRoutes.ATTENDANCE, "services", "learners", "reports",
                ShellRoutes.SYNC_CENTRE, ShellRoutes.CONFLICTS,
                ShellRoutes.FIRST_SYNC, ShellRoutes.MORE,
                // Registry v2 internal routes: each must select and
                // render its native screen (fake gateway has no
                // database, so the screen shows its honest
                // no-records status instead of crashing).
                ShellRoutes.HOMEWORK, ShellRoutes.EVENTS,
                ShellRoutes.TEXTBOOKS, ShellRoutes.MEETINGS,
                ShellRoutes.DOCUMENTS, "settings")) {
            instrumentation.runOnMainSync(() -> activity.selectRoute(route, true));
            instrumentation.waitForIdleSync();
            assertEquals(route, activity.selectedRouteKey());
        }
        // Finish on the main thread and drain posted Spinner callbacks
        // before tearDown clears prefs and the test gateway, so no stale
        // callback writes selection prefs or touches the gateway after
        // this test ends.
        finishActivity(activity);
    }

    @Test
    public void parentCannotOpenStaffTabsOrAttendance() {
        NativeShellActivity activity = launch("parent", true);
        // Home is staff-only; initial route falls back without crashing,
        // and staff routes stay unselectable.
        String before = activity.selectedRouteKey();
        instrumentation.runOnMainSync(() -> activity.selectRoute("marks", true));
        assertEquals(before, activity.selectedRouteKey());
        instrumentation.runOnMainSync(
                () -> activity.selectRoute(ShellRoutes.ATTENDANCE, true));
        // Attendance route opens only to show the staff-only message.
        assertEquals(ShellRoutes.ATTENDANCE, activity.selectedRouteKey());
        finishActivity(activity);
    }


    private Button findButton(View root, String text) {
        if (root instanceof Button
                && text.equals(((Button) root).getText().toString())) {
            return (Button) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                Button found = findButton(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test
    public void readyDoneAndTestOpenOverviewOffline() {
        // Ian 2026-12-20: OFFLINE MODE READY, but Done looped back
        // into setup / toasted for internet and Test went nowhere.
        // Offline (launch extra false) + READY must open Overview.
        final NativeShellActivity activity = launch("super_admin", true);
        instrumentation.runOnMainSync(
                () -> activity.selectRoute(ShellRoutes.FIRST_SYNC, false));
        instrumentation.waitForIdleSync();
        final Button[] open = new Button[1];
        instrumentation.runOnMainSync(() -> open[0] = findButton(
                activity.getWindow().getDecorView(), "Open offline app"));
        assertTrue("READY primary button present", open[0] != null);
        assertTrue(open[0].isEnabled());
        instrumentation.runOnMainSync(() -> open[0].performClick());
        instrumentation.waitForIdleSync();
        assertEquals("home", activity.selectedRouteKey());

        // Test offline readiness from READY also opens Overview,
        // with no connection.
        instrumentation.runOnMainSync(
                () -> activity.selectRoute(ShellRoutes.FIRST_SYNC, false));
        instrumentation.waitForIdleSync();
        final Button[] test = new Button[1];
        instrumentation.runOnMainSync(() -> test[0] = findButton(
                activity.getWindow().getDecorView(),
                "Test offline readiness"));
        assertTrue(test[0] != null);
        instrumentation.runOnMainSync(() -> test[0].performClick());
        instrumentation.waitForIdleSync();
        assertEquals("home", activity.selectedRouteKey());

        // New offline system (2026-12-23): the website has no
        // bottom bar, so the READY surface has no Home bottom-bar
        // button either — navigation is the portal drawer, which
        // reaches Overview (home) and Learners.
        instrumentation.runOnMainSync(
                () -> activity.selectRoute(ShellRoutes.FIRST_SYNC, false));
        instrumentation.waitForIdleSync();
        final Button[] home = new Button[1];
        instrumentation.runOnMainSync(() -> home[0] = findButton(
                activity.getWindow().getDecorView(), "Home"));
        assertTrue("no Home bottom-bar button", home[0] == null);
        instrumentation.runOnMainSync(
                () -> activity.selectRoute(ShellRoutes.MORE, false));
        instrumentation.waitForIdleSync();
        final Button[] overview = new Button[1];
        final Button[] learners = new Button[1];
        instrumentation.runOnMainSync(() -> {
            overview[0] = findButton(
                    activity.getWindow().getDecorView(), "Overview");
            learners[0] = findButton(
                    activity.getWindow().getDecorView(), "Learners");
        });
        assertTrue(overview[0] != null && overview[0].isEnabled());
        assertTrue(learners[0] != null && learners[0].isEnabled());
        instrumentation.runOnMainSync(() -> overview[0].performClick());
        instrumentation.waitForIdleSync();
        assertEquals("home", activity.selectedRouteKey());
        finishActivity(activity);
    }

    @Test
    public void mailLogTabIsNativeHonestOnlineOnly() {
        // Mail log has a native honest online-only screen
        // (ParityScreens.mailLog); routing it WebView showed a
        // generic blank "needs internet" page offline instead.
        TabRouter router = TabRouter.fromJson("{\"marks\":\"native\"}");
        assertEquals(TabRouter.Resolution.NATIVE,
                router.resolve("mail", false));
        assertEquals(TabRouter.Resolution.NATIVE,
                router.resolve("mail", true));
        assertEquals(TabRouter.Resolution.NATIVE,
                router.resolve("timetable", false));
    }
}
