package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.mukuyujuniorschool.portal.attendance.AttendanceRepository;
import com.mukuyujuniorschool.portal.conflicts.ConflictResolver;
import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.overview.PeriodFallback;
import com.mukuyujuniorschool.portal.provisioning.ReadinessVerifier;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.DatabaseKeyManager;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import com.mukuyujuniorschool.portal.sync.SyncManifestStore;
import com.mukuyujuniorschool.portal.sync.SyncStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Production {@link ShellDataGateway}: structured DAOs and the native
 * marks/attendance/conflict repositories on a single background
 * executor (the structured database forbids main-thread queries),
 * callbacks posted to the main thread.
 *
 * <p>Encryption: the structured database is opened encrypted through
 * {@link DatabaseKeyManager} (SQLCipher). With no key record on the
 * device (not enrolled) every call fails honestly and no plaintext
 * database is created; a wrong/corrupt key fails closed with records
 * preserved. Nothing in this class enrols anyone.
 */
public final class StructuredShellDataGateway implements ShellDataGateway {
    private interface Work<T> { T run() throws Exception; }

    private final Context appContext;
    private final String accountId;
    private final String schoolId;
    // Parallel: structure/streams/overview loads must not queue
    // serially behind each other on cold offline open (15s spinner).
    // Room/SQLite serializes writes; database() is synchronized.
    private final ExecutorService executor =
            Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private MukuyuNativeDatabase db;
    private volatile Structure cachedStructure;
    private DatabaseKeyManager.OpenedDatabase opened;
    private volatile boolean closed;

    public StructuredShellDataGateway(Context context, String accountId, String schoolId) {
        this.appContext = context.getApplicationContext();
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    /** Background thread only. */
    private synchronized MukuyuNativeDatabase database() throws Exception {
        if (db == null) {
            if (!DatabaseKeyManager.hasKeyRecord(appContext)) {
                throw new IllegalStateException(
                        "Offline records are not set up on this device yet. "
                        + "Open Offline setup while online to enrol.");
            }
            opened = DatabaseKeyManager.openEncryptedDatabase(appContext);
            db = opened.db;
        }
        return db;
    }

    private <T> void run(final Work<T> work, final Callback<T> callback) {
        if (closed) {
            if (callback != null) callback.onError("This section is closed.");
            return;
        }
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final T value = work.run();
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (!closed && callback != null) callback.onResult(value);
                        }
                    });
                } catch (final Exception failure) {
                    final String message = safeMessage(failure);
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (!closed && callback != null) callback.onError(message);
                        }
                    });
                }
            }
        });
    }

    private static String safeMessage(Exception failure) {
        String message = failure.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return "Something went wrong. Nothing was changed.";
        }
        // Repository validation messages are teacher-safe by design.
        return message;
    }

    @Override
    public void loadStructure(Callback<Structure> callback) {
        Structure cached = cachedStructure;
        if (cached != null) {
            // Every module asks for structure; serve the copy
            // instead of re-querying the encrypted DB each time.
            if (callback != null) callback.onResult(copyStructure(cached));
            return;
        }
        run(new Work<Structure>() {
            @Override public Structure run() throws Exception {
                MukuyuNativeDatabase database = database();
                Structure out = new Structure();
                out.grades = new ArrayList<Option>();
                for (GradeEntity row : database.structureDao().grades(accountId)) {
                    out.grades.add(new Option(row.id, row.name));
                }
                out.subjects = new ArrayList<Option>();
                for (SubjectEntity row : database.structureDao()
                        .subjectsPage(accountId, 500, 0)) {
                    out.subjects.add(new Option(row.id, row.name));
                }
                out.exams = new ArrayList<Option>();
                for (ExamEntity row : database.structureDao().exams(accountId)) {
                    out.exams.add(new Option(row.id, row.name));
                    if (out.defaultExamId == null && row.isActive) {
                        out.defaultExamId = row.id;
                    }
                }
                if (out.defaultExamId == null && !out.exams.isEmpty()) {
                    out.defaultExamId = out.exams.get(0).id;
                }
                out.years = new ArrayList<Option>();
                List<PeriodFallback.Row> yearRows =
                        new ArrayList<PeriodFallback.Row>();
                for (AcademicYearEntity row : database.structureDao().years(accountId)) {
                    out.years.add(new Option(row.id, row.name));
                    yearRows.add(new PeriodFallback.Row(row.id,
                            row.name, row.sortOrder, row.isCurrent));
                }
                com.mukuyujuniorschool.portal.structured.SchoolProfileEntity profile =
                        database.structureDao().schoolProfile(accountId);
                out.terms = new ArrayList<Option>();
                List<PeriodFallback.Row> termRows =
                        new ArrayList<PeriodFallback.Row>();
                for (TermEntity row : database.structureDao().terms(accountId)) {
                    out.terms.add(new Option(row.id, row.name));
                    termRows.add(new PeriodFallback.Row(row.id,
                            row.name, row.sortOrder, false));
                }
                java.util.Set<String> markPeriods =
                        new java.util.HashSet<String>();
                for (com.mukuyujuniorschool.portal.structured.MarkPeriodRow row
                        : database.marksDao().markPeriods(accountId)) {
                    markPeriods.add(PeriodFallback.periodKey(
                            row.yearId, row.termId));
                }
                // Same fallback as Analysis: explicit profile/current
                // first, otherwise latest non-future year/term with
                // recorded marks -- never a future year (years sort
                // name DESC, so get(0) could be next year) and never
                // Term 1 merely because it sorts first.
                String[] period = PeriodFallback.resolve(yearRows,
                        termRows,
                        profile == null ? null : profile.activeYearId,
                        profile == null ? null : profile.activeTermId,
                        markPeriods, AttendanceRepository.todayNairobi());
                out.defaultYearId = period[0];
                out.defaultTermId = period[1];
                out.markPeriodKeys = markPeriods;
                cachedStructure = out;
                return copyStructure(out);
            }
        }, callback);
    }

    private static Structure copyStructure(Structure in) {
        Structure out = new Structure();
        out.grades = new ArrayList<Option>(in.grades);
        out.subjects = new ArrayList<Option>(in.subjects);
        out.exams = new ArrayList<Option>(in.exams);
        out.years = new ArrayList<Option>(in.years);
        out.terms = new ArrayList<Option>(in.terms);
        out.defaultYearId = in.defaultYearId;
        out.defaultTermId = in.defaultTermId;
        out.defaultExamId = in.defaultExamId;
        out.markPeriodKeys = in.markPeriodKeys == null ? null
                : new java.util.HashSet<String>(in.markPeriodKeys);
        return out;
    }

    @Override
    public void loadStreams(final String gradeId, Callback<List<Option>> callback) {
        run(new Work<List<Option>>() {
            @Override public List<Option> run() throws Exception {
                List<Option> out = new ArrayList<Option>();
                if (gradeId == null) return out;
                for (StreamEntity row : database().structureDao()
                        .streamsForGrade(accountId, gradeId)) {
                    out.add(new Option(row.id, row.name));
                }
                return out;
            }
        }, callback);
    }

    @Override
    public void loadLearners(final String gradeId, final String streamId,
                             Callback<List<Option>> callback) {
        run(new Work<List<Option>>() {
            @Override public List<Option> run() throws Exception {
                List<Option> out = new ArrayList<Option>();
                if (gradeId == null || streamId == null) return out;
                for (LearnerEntity row : database().learnerDao()
                        .classRosterPage(accountId, gradeId, streamId, 500, 0)) {
                    out.add(new Option(row.id, learnerLabel(row)));
                }
                return out;
            }
        }, callback);
    }

    @Override
    public void searchLearners(final String query, Callback<List<Option>> callback) {
        run(new Work<List<Option>>() {
            @Override public List<Option> run() throws Exception {
                List<Option> out = new ArrayList<Option>();
                String trimmed = query == null ? "" : query.trim();
                if (trimmed.isEmpty()) return out;
                String escaped = trimmed.replace("\\", "\\\\")
                        .replace("%", "\\%").replace("_", "\\_");
                for (LearnerEntity row : database().learnerDao()
                        .search(accountId, "%" + escaped + "%", 100, 0)) {
                    out.add(new Option(row.id, learnerLabel(row)));
                }
                return out;
            }
        }, callback);
    }

    private static String learnerLabel(LearnerEntity row) {
        return row.admissionNumber == null || row.admissionNumber.isEmpty()
                ? row.fullName
                : row.fullName + " (" + row.admissionNumber + ")";
    }

    private MarksRepository.Selection marksSelection(ShellSelection selection) {
        MarksRepository.Selection out = new MarksRepository.Selection();
        out.gradeId = selection.gradeId;
        out.streamId = selection.streamId;
        out.subjectId = selection.subjectId;
        out.examId = selection.examId;
        out.yearId = selection.yearId;
        out.termId = selection.termId;
        return out;
    }

    @Override
    public void loadMarksSheet(final ShellSelection requestedSelection,
                               Callback<MarksSheet> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        run(new Work<MarksSheet>() {
            @Override public MarksSheet run() throws Exception {
                MarksRepository repository =
                        new MarksRepository(database(), accountId, schoolId);
                MarksSheet out = new MarksSheet();
                out.rows = repository.sheet(marksSelection(selection));
                out.bands = repository.bands();
                return out;
            }
        }, callback);
    }

    @Override
    public void loadPreviousCat(final ShellSelection requestedSelection,
                                Callback<PreviousCat> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        run(new Work<PreviousCat>() {
            @Override public PreviousCat run() throws Exception {
                PreviousCat out = new PreviousCat();
                java.util.List<ExamEntity> exams =
                        new java.util.ArrayList<ExamEntity>(
                                database().structureDao().exams(accountId));
                java.util.Collections.sort(exams,
                        new java.util.Comparator<ExamEntity>() {
                            @Override public int compare(ExamEntity a, ExamEntity b) {
                                return a.sortOrder - b.sortOrder;
                            }
                        });
                int index = -1;
                for (int i = 0; i < exams.size(); i++) {
                    if (exams.get(i).id.equals(selection.examId)) index = i;
                }
                if (index <= 0) return out;
                ExamEntity previous = exams.get(index - 1);
                out.examName = previous.name;
                MarksRepository repository =
                        new MarksRepository(database(), accountId, schoolId);
                ShellSelection previousSelection = selection.copy();
                previousSelection.examId = previous.id;
                for (com.mukuyujuniorschool.portal.structured.ClassSheetRow row
                        : repository.sheet(marksSelection(previousSelection))) {
                    if (row.score != null) out.scores.put(row.learnerId, row.score);
                }
                return out;
            }
        }, callback);
    }

    @Override
    public void saveMarks(final ShellSelection requestedSelection,
                          final List<MarksRepository.Entry> requestedEntries,
                          Callback<MarksRepository.SaveResult> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        final List<MarksRepository.Entry> entries =
                new ArrayList<MarksRepository.Entry>(requestedEntries);
        run(new Work<MarksRepository.SaveResult>() {
            @Override public MarksRepository.SaveResult run() throws Exception {
                return new MarksRepository(database(), accountId, schoolId)
                        .saveSheet(marksSelection(selection), entries,
                                System.currentTimeMillis());
            }
        }, callback);
    }

    @Override
    public void loadRemarks(final ShellSelection requestedSelection,
                            Callback<java.util.Map<String, String>> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        run(new Work<java.util.Map<String, String>>() {
            @Override public java.util.Map<String, String> run() throws Exception {
                return new MarksRepository(database(), accountId, schoolId)
                        .remarksForSheet(marksSelection(selection));
            }
        }, callback);
    }

    @Override
    public void saveRemarks(final ShellSelection requestedSelection,
                            final java.util.Map<String, String> requestedRemarks,
                            Callback<MarksRepository.RemarkResult> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        final java.util.Map<String, String> remarks =
                new java.util.HashMap<String, String>(requestedRemarks);
        run(new Work<MarksRepository.RemarkResult>() {
            @Override public MarksRepository.RemarkResult run() throws Exception {
                return new MarksRepository(database(), accountId, schoolId)
                        .saveRemarks(marksSelection(selection), remarks,
                                System.currentTimeMillis());
            }
        }, callback);
    }

    @Override
    public void loadMerit(final ShellSelection requestedSelection,
                          Callback<List<MarksCalculator.LearnerResult>> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        run(new Work<List<MarksCalculator.LearnerResult>>() {
            @Override public List<MarksCalculator.LearnerResult> run() throws Exception {
                return new MarksRepository(database(), accountId, schoolId)
                        .meritList(marksSelection(selection));
            }
        }, callback);
    }

    @Override
    public void loadRegister(final ShellSelection requestedSelection,
                             Callback<List<AttendanceRepository.RegisterRow>> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        run(new Work<List<AttendanceRepository.RegisterRow>>() {
            @Override public List<AttendanceRepository.RegisterRow> run() throws Exception {
                return new AttendanceRepository(database(), accountId, schoolId)
                        .register(selection.gradeId, selection.streamId, selection.date);
            }
        }, callback);
    }

    @Override
    public void saveRegister(final ShellSelection requestedSelection,
                             final Map<String, String> requestedEntries,
                             Callback<AttendanceRepository.SaveResult> callback) {
        // Snapshot now: the caller's live selection may
        // change before the background work runs, and a sheet
        // or save must stay bound to the selection it was
        // requested for.
        final ShellSelection selection = requestedSelection.copy();
        final Map<String, String> entries =
                new java.util.HashMap<String, String>(requestedEntries);
        run(new Work<AttendanceRepository.SaveResult>() {
            @Override public AttendanceRepository.SaveResult run() throws Exception {
                return new AttendanceRepository(database(), accountId, schoolId)
                        .saveRegister(selection.gradeId, selection.streamId,
                                selection.date, entries,
                                AttendanceRepository.todayNairobi(),
                                selection.yearId, selection.termId);
            }
        }, callback);
    }

    private SyncStatus readStatus() throws Exception {
        boolean enrolled = database().syncDao().deviceEnrolment(accountId) != null;
        // Local counts must show even while the sync engine flag is off;
        // enrolment state, not the engine flag, decides "not set up".
        return SyncStatus.read(database(), accountId, true, enrolled);
    }

    @Override
    public void loadSyncStatus(Callback<SyncStatus> callback) {
        run(new Work<SyncStatus>() {
            @Override public SyncStatus run() throws Exception { return readStatus(); }
        }, callback);
    }

    @Override
    public void loadSyncCentre(Callback<SyncCentreData> callback) {
        run(new Work<SyncCentreData>() {
            @Override public SyncCentreData run() throws Exception {
                ConflictResolver resolver =
                        new ConflictResolver(database(), accountId, schoolId);
                SyncCentreData out = new SyncCentreData();
                out.counts = resolver.counts();
                out.conflicts = resolver.openConflicts(100, 0);
                out.status = readStatus();
                return out;
            }
        }, callback);
    }

    @Override
    public void retryFailed(Callback<Integer> callback) {
        run(new Work<Integer>() {
            @Override public Integer run() throws Exception {
                return new ConflictResolver(database(), accountId, schoolId)
                        .prepareSendNow();
            }
        }, callback);
    }

    @Override
    public void resolveConflict(final ConflictEntity conflict, final boolean keepMine,
                                Callback<Boolean> callback) {
        run(new Work<Boolean>() {
            @Override public Boolean run() throws Exception {
                ConflictResolver resolver =
                        new ConflictResolver(database(), accountId, schoolId);
                if (keepMine) resolver.keepMine(conflict);
                else resolver.useServer(conflict);
                return Boolean.TRUE;
            }
        }, callback);
    }

    @Override
    public void loadDashboard(Callback<DashboardData> callback) {
        run(new Work<DashboardData>() {
            @Override public DashboardData run() throws Exception {
                DashboardData out = new DashboardData();
                out.learnerCount = database().learnerDao().learnerCount(accountId);
                out.gradeCount = database().structureDao().gradeCount(accountId);
                com.mukuyujuniorschool.portal.structured.AccountProfileEntity profile =
                        database().accountDao().accountProfile(accountId);
                if (profile != null) {
                    out.fullName = profile.fullName;
                    out.email = profile.email;
                }
                com.mukuyujuniorschool.portal.structured.SchoolProfileEntity school =
                        database().structureDao().schoolProfile(accountId);
                if (school != null) out.schoolName = school.name;
                int unread = 0;
                int unreadNews = 0;
                for (com.mukuyujuniorschool.portal.structured.NotificationEntity n
                        : database().accountDao().notificationsPage(accountId, 500, 0)) {
                    if (!n.isRead) {
                        if ("newsletter".equals(n.kind)) unreadNews++;
                        else unread++;
                    }
                }
                out.unreadNotifications = unread;
                out.unreadNewsletters = unreadNews;
                // Portal Overview KPIs/sections from the same local
                // analysis the Analysis tab uses (missing marks
                // excluded, never zero).
                try {
                    com.mukuyujuniorschool.portal.parity.ParityRepository
                            .Analysis analysis =
                            new com.mukuyujuniorschool.portal.parity
                                    .ParityRepository(database(), accountId,
                                            schoolId)
                                    .analysis(null, null, null, null);
                    out.schoolMean = analysis.mean;
                    out.recordedMarks = analysis.recordedMarks;
                    out.expectedMarks = analysis.expectedMarks;
                    out.subjectMeans = analysis.subjectMeans;
                    out.gradeMeans = analysis.gradeMeans;
                    out.topLearners = analysis.topLearners;
                    out.bandDistribution = analysis.bandDistribution;
                    out.incompleteLearners = analysis.incompleteLearners;
                    if (analysis.gradeMeans != null
                            && !analysis.gradeMeans.isEmpty()
                            && analysis.gradeMeans.get(0).mean != null) {
                        out.topClassLabel = analysis.gradeMeans.get(0).label;
                        out.topClassMean = analysis.gradeMeans.get(0).mean;
                    }
                    if (analysis.streamMeans != null
                            && !analysis.streamMeans.isEmpty()
                            && analysis.streamMeans.get(0).mean != null) {
                        out.topStreamLabel = analysis.streamMeans.get(0).label;
                        out.topStreamMean = analysis.streamMeans.get(0).mean;
                    }
                } catch (Exception ignored) {
                    // KPI cards show dashes; dashboard still renders.
                }
                java.util.List<com.mukuyujuniorschool.portal.structured.TermEntity> terms =
                        database().structureDao().terms(accountId);
                java.util.List<com.mukuyujuniorschool.portal.structured.AcademicYearEntity> years =
                        database().structureDao().years(accountId);
                // Same resolved period as loadStructure/Analysis,
                // not newest-named (possibly future) year + latest
                // term regardless of profile or recorded marks.
                List<PeriodFallback.Row> yearRows =
                        new ArrayList<PeriodFallback.Row>();
                for (com.mukuyujuniorschool.portal.structured.AcademicYearEntity row : years) {
                    yearRows.add(new PeriodFallback.Row(row.id,
                            row.name, row.sortOrder, row.isCurrent));
                }
                List<PeriodFallback.Row> termRows =
                        new ArrayList<PeriodFallback.Row>();
                for (com.mukuyujuniorschool.portal.structured.TermEntity row : terms) {
                    termRows.add(new PeriodFallback.Row(row.id,
                            row.name, row.sortOrder, false));
                }
                com.mukuyujuniorschool.portal.structured.SchoolProfileEntity schoolProfile =
                        database().structureDao().schoolProfile(accountId);
                java.util.Set<String> markPeriods =
                        new java.util.HashSet<String>();
                for (com.mukuyujuniorschool.portal.structured.MarkPeriodRow row
                        : database().marksDao().markPeriods(accountId)) {
                    markPeriods.add(PeriodFallback.periodKey(
                            row.yearId, row.termId));
                }
                String[] period = PeriodFallback.resolve(yearRows,
                        termRows,
                        schoolProfile == null ? null : schoolProfile.activeYearId,
                        schoolProfile == null ? null : schoolProfile.activeTermId,
                        markPeriods, AttendanceRepository.todayNairobi());
                String term = null;
                String year = null;
                for (com.mukuyujuniorschool.portal.structured.TermEntity row : terms) {
                    if (row.id.equals(period[1])) term = row.name;
                }
                for (com.mukuyujuniorschool.portal.structured.AcademicYearEntity row : years) {
                    if (row.id.equals(period[0])) year = row.name;
                }
                if (term != null && year != null) {
                    out.viewingLabel = "Viewing " + term + " \u00b7 " + year
                            + " \u00b7 All grades \u00b7 All streams";
                }
                out.status = readStatus();
                out.readiness = verifyReadiness();
                return out;
            }
        }, callback);
    }

    private ReadinessVerifier.ReadyReport verifyReadiness() throws Exception {
        return new ReadinessVerifier(database(), new SyncManifestStore(appContext),
                new com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager(
                        new com.mukuyujuniorschool.portal.offlineauth
                                .SharedPreferencesOfflineAuthStorage(appContext),
                        new com.mukuyujuniorschool.portal.offlineauth
                                .KeystoreOuterWrap(),
                        new com.mukuyujuniorschool.portal.offlineauth
                                .AndroidAuthClock()))
                .verify(accountId, -1, System.currentTimeMillis());
    }

    @Override
    public void loadReadiness(Callback<ReadinessVerifier.ReadyReport> callback) {
        run(new Work<ReadinessVerifier.ReadyReport>() {
            @Override public ReadinessVerifier.ReadyReport run() throws Exception {
                return verifyReadiness();
            }
        }, callback);
    }

    @Override
    public void loadDatabase(Callback<MukuyuNativeDatabase> callback) {
        run(new Work<MukuyuNativeDatabase>() {
            @Override public MukuyuNativeDatabase run() throws Exception { return database(); }
        }, callback);
    }

    @Override
    public void runBackground(final Runnable work, Callback<Boolean> callback) {
        run(new Work<Boolean>() {
            @Override public Boolean run() throws Exception {
                work.run();
                return Boolean.TRUE;
            }
        }, callback);
    }

    @Override
    public void close() {
        closed = true;
        executor.shutdown();
        // Database instance is left for the process; closing it here
        // could race an in-flight repository transaction, and the
        // passphrase array must stay valid while it is open. The
        // executor shutdown stops new shell work.
    }
}
