package com.mukuyujuniorschool.portal.shell;

import com.mukuyujuniorschool.portal.attendance.AttendanceRepository;
import com.mukuyujuniorschool.portal.conflicts.ConflictResolver;
import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.provisioning.ReadinessVerifier;
import com.mukuyujuniorschool.portal.structured.ClassSheetRow;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.sync.SyncStatus;
import java.util.List;
import java.util.Map;

/**
 * Async data seam between the native shell and the structured Room
 * database / repositories. All database work happens off the main
 * thread in the production implementation
 * ({@link StructuredShellDataGateway}); callbacks are delivered on the
 * main thread. Instrumentation tests inject a fake gateway through
 * {@code NativeShellActivity.setGatewayForTest}.
 *
 * <p>The shell only constructs a gateway when the shell flag is on and
 * an enrolled account id was supplied; with the flag off (default)
 * nothing here is touched and existing behaviour is unchanged.
 */
public interface ShellDataGateway {
    interface Callback<T> {
        void onResult(T value);
        /** Human-readable, teacher/parent-safe message; never raw SQL. */
        void onError(String message);
    }

    final class Option {
        public final String id;
        public final String label;
        public Option(String id, String label) {
            this.id = id;
            this.label = label == null ? "" : label;
        }
        @Override public String toString() { return label; }
    }

    /** Reference data for the selection pickers (structured DAOs). */
    final class Structure {
        public List<Option> grades;
        public List<Option> subjects;
        public List<Option> exams;
        public List<Option> years;
        public List<Option> terms;
        /** Sensible defaults (current year, first term, active exam). */
        public String defaultYearId;
        public String defaultTermId;
        public String defaultExamId;
        /** PeriodFallback.periodKey keys with recorded marks. */
        public java.util.Set<String> markPeriodKeys;
    }

    final class MarksSheet {
        public List<ClassSheetRow> rows;
        public List<MarksCalculator.Band> bands;
    }

    final class SyncCentreData {
        public ConflictResolver.Counts counts;
        public List<ConflictEntity> conflicts;
        public SyncStatus status;
    }

    final class DashboardData {
        public int learnerCount;
        public int gradeCount;
        /** Portal Overview parity fields, all from the local replica. */
        public String fullName;
        public String schoolName;
        public String viewingLabel;
        public int unreadNotifications;
        public int unreadNewsletters;
        public String email;
        /** Portal Overview KPI/section data from the local replica. */
        public Double schoolMean;
        public String topClassLabel;
        public Double topClassMean;
        public String topStreamLabel;
        public Double topStreamMean;
        public int recordedMarks;
        public int expectedMarks;
        public java.util.List<com.mukuyujuniorschool.portal.parity
                .ParityAnalytics.GroupMean> subjectMeans;
        public java.util.List<com.mukuyujuniorschool.portal.parity
                .ParityAnalytics.GroupMean> gradeMeans;
        public java.util.List<com.mukuyujuniorschool.portal.marks
                .MarksCalculator.LearnerResult> topLearners;
        public java.util.Map<String, Integer> bandDistribution;
        public int incompleteLearners;
        public SyncStatus status;
        public ReadinessVerifier.ReadyReport readiness;
    }

    void loadStructure(Callback<Structure> callback);
    void loadStreams(String gradeId, Callback<List<Option>> callback);
    void loadLearners(String gradeId, String streamId,
                      Callback<List<Option>> callback);
    /** Name/admission search over the account-scoped learner replica. */
    void searchLearners(String query, Callback<List<Option>> callback);

    void loadMarksSheet(ShellSelection selection, Callback<MarksSheet> callback);

    /** Previous CAT scores for fill-blanks (portal marks-view). */
    final class PreviousCat {
        public String examName;
        public java.util.Map<String, Double> scores =
                new java.util.HashMap<String, Double>();
    }

    void loadPreviousCat(ShellSelection selection,
                         Callback<PreviousCat> callback);
    void saveMarks(ShellSelection selection, List<MarksRepository.Entry> entries,
                   Callback<MarksRepository.SaveResult> callback);
    void loadRemarks(ShellSelection selection,
                     Callback<java.util.Map<String, String>> callback);
    void saveRemarks(ShellSelection selection,
                     java.util.Map<String, String> remarks,
                     Callback<MarksRepository.RemarkResult> callback);
    void loadMerit(ShellSelection selection,
                   Callback<List<MarksCalculator.LearnerResult>> callback);

    void loadRegister(ShellSelection selection,
                      Callback<List<AttendanceRepository.RegisterRow>> callback);
    void saveRegister(ShellSelection selection, Map<String, String> entries,
                      Callback<AttendanceRepository.SaveResult> callback);

    void loadSyncStatus(Callback<SyncStatus> callback);
    void loadSyncCentre(Callback<SyncCentreData> callback);
    /**
     * Prepare waiting + failed operations to send now (backoff
     * cleared); result is how many are ready to send. The caller
     * triggers the sync run.
     */
    void retryFailed(Callback<Integer> callback);
    void resolveConflict(ConflictEntity conflict, boolean keepMine,
                         Callback<Boolean> callback);

    void loadDashboard(Callback<DashboardData> callback);
    void loadReadiness(Callback<ReadinessVerifier.ReadyReport> callback);

    /**
     * The structured database, opened off the main thread, for external
     * tab modules (learners/reports) that run their own DAOs. Callers
     * must do their queries off the main thread; the database forbids
     * main-thread queries.
     */
    void loadDatabase(Callback<MukuyuNativeDatabase> callback);

    /** Run work on the gateway's background executor, then callback. */
    void runBackground(Runnable work, Callback<Boolean> callback);

    void close();
}
