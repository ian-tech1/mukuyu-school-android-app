package com.mukuyujuniorschool.portal.reports;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.learners.LearnerFlags;
import com.mukuyujuniorschool.portal.learners.LearnerRepository;
import com.mukuyujuniorschool.portal.shell.ShellDataGateway;
import com.mukuyujuniorschool.portal.shell.ShellModuleContext;
import com.mukuyujuniorschool.portal.shell.ShellTabModule;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Shell adapter for the native report-cards tab (loaded reflectively
 * by ShellExternalModules at exactly this class name). Wires
 * {@link ReportCardView} to {@link ReportRepository} +
 * {@link ReportPdfWriter} + {@link ReportFileActions} over the
 * structured database handed out by the shell gateway. Generation and
 * Downloads copies run on the gateway's background executor; results
 * return on the main thread.
 *
 * <p>Flag/read-only contract:
 * <ul>
 *   <li>Not enrolled, or {@link ReportFlags} off: honest message and
 *       portal fallback when online; no report surface that cannot
 *       generate (the repository refuses while disabled anyway).</li>
 *   <li>Shell read-only routing (native_readonly_offline while
 *       offline) does not block generation: a report card only reads
 *       the replica and writes a cache PDF - it changes no school
 *       record and queues nothing to sync. Blocking it would defeat
 *       offline reports, which are the point of this module. Role
 *       scoping is still enforced by ReportRepository (parent: linked
 *       children, student: self, whole-class: staff only).</li>
 * </ul>
 *
 * <p>Deliberate gaps, stated to the user rather than faked:
 * <ul>
 *   <li>Class positions / period averages are shown only when
 *       CohortCompleteness proves the cohort from the completed
 *       bootstrap manifest plus account scope (admin/super-admin:
 *       grade+stream; class teacher of the exact target grade/stream
 *       in the active year: stream). Parent/student
 *       devices omit and disclose them.</li>
 *   <li>QR/report links are omitted: the report link code
 *       (publicCode) never syncs, so no honest QR can be drawn
 *       offline yet. KJSEA pathway estimates are computed from
 *       synced marks; recorded pathway results do not sync.</li>
 *   <li>"Save as..." (SAF) cannot complete here: ShellModuleContext
 *       gives no activity-result channel and NativeShellActivity does
 *       not forward onActivityResult to modules, so launching the
 *       picker would silently drop the chosen destination. The button
 *       explains this and points at Save to Downloads. Closing the gap
 *       needs a shell change (forward the result, then
 *       ReportFileActions.copyToUri off the main thread).</li>
 *   <li>The bundled school logo is drawn (no synced logo field
 *       exists in the registry).</li>
 * </ul>
 *
 * <p>Sheet preview renders the same bundle/layout ops as the PDF
 * in-app before any download; class-set page order (best to
 * lowest / admission number / name) reorders pages only.
 *
 * <p>The learner picker is filled from LearnerRepository.search
 * (role-scoped: staff see the replica, parents linked children,
 * students themselves), not the gateway's unscoped name search, so a
 * parent never sees other learners' names here. Stream options
 * carry their grade id and the view offers only the selected
 * grade's streams; ReportRepository still rejects a stream that is
 * not in the chosen grade.
 */
public final class ReportsModule implements ShellTabModule {
    /** Public no-argument constructor required by the shell loader. */
    public ReportsModule() { }

    private interface Work<T> { T run() throws Exception; }
    private interface Done<T> { void onDone(T value); }

    private static final int REQUEST_WRITE_DOWNLOADS = 4711;

    @Override
    public View createView(final ShellModuleContext shell) {
        if (!shell.enrolled()) {
            return messageView(shell, "Report cards",
                    "Offline mode is not set up on this device yet. Sign in "
                            + "online and finish offline setup before "
                            + "generating report cards without internet.",
                    "reports");
        }
        // Enrolled shell = verified bootstrap; heal the flag for
        // devices that enrolled before it was wired to setup.
        ReportFlags flags = ReportFlags.forEnrolledDevice(
                shell.context, shell.enrolled(), shell.accountId);
        if (!flags.reportPdfEnabled()) {
            return messageView(shell, "Report cards",
                    "Generating report-card PDFs in the app is not enabled "
                            + "on this device yet."
                            + (shell.online
                                    ? " Use the school portal for report cards."
                                    : " Report cards need an internet "
                                            + "connection for now."),
                    "reports");
        }
        final ReportCardView view = new ReportCardView(shell.context);
        view.showMessage("Showing the latest term with results. "
                + "Change the year, term or exams if you need another "
                + "period.");
        Session session = new Session(shell, view, flags);
        view.setListener(session);
        session.loadOptions();
        return view;
    }

    private static final class Session implements ReportCardView.Listener {
        private final ShellModuleContext shell;
        private final ReportCardView view;
        private final ReportFlags flags;
        private final Map<String, String> learnerLabels =
                new HashMap<String, String>();
        private final Map<String, String> gradeLabels =
                new HashMap<String, String>();
        private final Map<String, String> streamLabels =
                new HashMap<String, String>();
        private ReportRepository repository;
        private MukuyuNativeDatabase database;
        private boolean positionsShown;
        private LearnerRepository learnerSearch;
        private boolean busy;
        /**
         * Bumped on every selection/input change and every new
         * preview/generation. Async results carrying an older token
         * are discarded (and their file deleted) instead of
         * resurrecting a stale sheet after the user moved on.
         */
        private int generationToken;
        private File generatedFile;
        private String generatedTitle;
        private boolean generatedPending;
        /** Descriptive Downloads name; working file is opaque. */
        private String generatedDisplayName;
        private ReportRepository.Bundle previewBundle;
        private String previewFileStem;
        private String previewTitle;

        Session(ShellModuleContext shell, ReportCardView view,
                ReportFlags flags) {
            this.shell = shell;
            this.view = view;
            this.flags = flags;
        }

        void loadOptions() {
            shell.gateway.loadStructure(
                    new ShellDataGateway.Callback<ShellDataGateway.Structure>() {
                        @Override public void onResult(
                                ShellDataGateway.Structure structure) {
                            view.setYears(convert(structure.years, null),
                                    structure.defaultYearId);
                            view.setTerms(convert(structure.terms, null),
                                    structure.defaultTermId);
                            view.setExams(convert(structure.exams, null));
                            view.setGrades(convert(structure.grades,
                                    gradeLabels),
                                    shell.selection.gradeId,
                                    shell.selection.streamId);
                            loadAllStreams(structure.grades);
                        }
                        @Override public void onError(String message) {
                            view.showMessage(message);
                        }
                    });
            shell.gateway.loadDatabase(
                    new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                        @Override public void onResult(MukuyuNativeDatabase db) {
                            database = db;
                            repository = new ReportRepository(db,
                                    shell.accountId, flags);
                            // Read-only, role-scoped learner listing only;
                            // learner writes stay behind LearnerFlags in
                            // the learners tab.
                            learnerSearch = new LearnerRepository(db,
                                    shell.accountId, shell.schoolId,
                                    LearnerFlags.disabled());
                            loadLearners();
                            view.reloadAttendance();
                        }
                        @Override public void onError(String message) {
                            view.showMessage(message);
                        }
                    });
        }

        private List<ReportCardView.Option> convert(
                List<ShellDataGateway.Option> rows,
                Map<String, String> labels) {
            List<ReportCardView.Option> out =
                    new ArrayList<ReportCardView.Option>();
            if (rows != null) {
                for (ShellDataGateway.Option row : rows) {
                    if (row == null || row.id == null
                            || row.id.trim().isEmpty()) continue;
                    out.add(new ReportCardView.Option(row.id, row.label));
                    if (labels != null) labels.put(row.id, row.label);
                }
            }
            return out;
        }

        private void loadAllStreams(
                final List<ShellDataGateway.Option> grades) {
            final List<ReportCardView.Option> streams =
                    new ArrayList<ReportCardView.Option>();
            if (grades == null || grades.isEmpty()) {
                view.setStreams(streams);
                return;
            }
            final int[] remaining = new int[]{grades.size()};
            for (final ShellDataGateway.Option grade : grades) {
                if (grade == null || grade.id == null
                        || grade.id.trim().isEmpty()) {
                    if (--remaining[0] == 0) view.setStreams(streams);
                    continue;
                }
                shell.gateway.loadStreams(grade.id,
                        new ShellDataGateway.Callback<
                                List<ShellDataGateway.Option>>() {
                            @Override public void onResult(
                                    List<ShellDataGateway.Option> rows) {
                                if (rows != null) {
                                    for (ShellDataGateway.Option stream
                                            : rows) {
                                        streams.add(new ReportCardView
                                                .Option(stream.id,
                                                        stream.label,
                                                        grade.id));
                                        streamLabels.put(stream.id,
                                                grade.label + " - "
                                                        + stream.label);
                                    }
                                }
                                if (--remaining[0] == 0) {
                                    view.setStreams(streams);
                                }
                            }
                            @Override public void onError(String message) {
                                if (--remaining[0] == 0) {
                                    view.setStreams(streams);
                                }
                                view.showMessage(message);
                            }
                        });
            }
        }

        private List<ReportCardView.Option> learnerOptions(
                List<LearnerRepository.Summary> results) {
            List<ReportCardView.Option> options =
                    new ArrayList<ReportCardView.Option>();
            for (LearnerRepository.Summary summary : results) {
                String label = (summary.roll == null
                        || summary.roll.trim().isEmpty() ? ""
                        : summary.roll.trim() + ". ")
                        + summary.fullName
                        + (summary.provisionalAdmission
                                ? ""
                                : " (" + summary.admissionNumber + ")")
                        + (summary.gradeName == null
                                ? "" : " - " + summary.gradeName
                                        + (summary.streamName == null
                                                ? ""
                                                : " " + summary.streamName));
                options.add(new ReportCardView.Option(summary.id, label));
                learnerLabels.put(summary.id, summary.fullName);
            }
            return options;
        }

        private void loadLearners() {
            run(new Work<List<LearnerRepository.Summary>>() {
                @Override public List<LearnerRepository.Summary> run() {
                    return learnerSearch.search("", 500, 0);
                }
            }, new Done<List<LearnerRepository.Summary>>() {
                @Override public void onDone(
                        List<LearnerRepository.Summary> results) {
                    List<ReportCardView.Option> options =
                            learnerOptions(results);
                    view.setLearners(options);
                    if (options.isEmpty()) {
                        view.showMessage("No learners are saved on this "
                                + "device yet. Sync first, then generate "
                                + "report cards.");
                    }
                }
            });
        }

        private int searchSequence;

        @Override public void onSelectionChanged() {
            generationToken++;
            previewBundle = null;
            previewFileStem = null;
            previewTitle = null;
            generatedFile = null;
            generatedTitle = null;
            generatedDisplayName = null;
            view.setReportReady(false);
        }

        /** True (after discarding) when a result is stale. */
        private boolean discardIfStale(int token, File file) {
            if (token == generationToken) return false;
            if (file != null) file.delete();
            view.showMessage("Selection changed, so that sheet was "
                    + "discarded. Preview or download again for the "
                    + "current selection.");
            return true;
        }

        /**
         * Search the local database by name/admission (role-scoped
         * in LearnerRepository), so a learner beyond the first 500
         * loaded is still findable. Stale results are dropped by
         * sequence and again by the view's query check.
         */
        @Override public void onLearnerSearch(final String query) {
            if (learnerSearch == null) return;
            final int sequence = ++searchSequence;
            final List<LearnerRepository.Summary>[] holder =
                    new List[1];
            shell.gateway.runBackground(new Runnable() {
                @Override public void run() {
                    try {
                        holder[0] = learnerSearch.search(
                                query == null ? "" : query, 100, 0);
                    } catch (Exception ignored) {
                        holder[0] = null;
                    }
                }
            }, new ShellDataGateway.Callback<Boolean>() {
                @Override public void onResult(Boolean ignored) {
                    if (sequence != searchSequence || holder[0] == null) {
                        return;
                    }
                    view.applyLearnerSearch(query,
                            learnerOptions(holder[0]));
                }
                @Override public void onError(String message) { }
            });
        }

        // ---------------------------------------------------- listener

        @Override public void onGenerateIndividual(
                final ReportPeriod period, final String learnerId) {
            generate(new Work<ReportRepository.Bundle>() {
                @Override public ReportRepository.Bundle run()
                        throws Exception {
                    return repository.individual(period, learnerId,
                            optionsForLearner(period, learnerId));
                }
            }, "report-card-" + label(learnerLabels, learnerId, "learner"),
                    "Report card - "
                            + label(learnerLabels, learnerId, "learner"));
        }

        @Override public void onGenerateWholeClass(
                final ReportPeriod period, final String gradeId,
                final String streamId, final ReportOrder order) {
            generate(new Work<ReportRepository.Bundle>() {
                @Override public ReportRepository.Bundle run()
                        throws Exception {
                    return repository.wholeClass(period, gradeId, streamId,
                            options(period, gradeId, streamId), order);
                }
            }, "report-cards-" + label(streamLabels, streamId, "class"),
                    "Report cards - "
                            + label(streamLabels, streamId, "class"));
        }

        @Override public void onPreviewIndividual(
                final ReportPeriod period, final String learnerId) {
            preview(new Work<ReportRepository.Bundle>() {
                @Override public ReportRepository.Bundle run()
                        throws Exception {
                    return repository.individual(period, learnerId,
                            optionsForLearner(period, learnerId));
                }
            }, "report-card-" + label(learnerLabels, learnerId, "learner"),
                    "Report card - "
                            + label(learnerLabels, learnerId, "learner"));
        }

        @Override public void onPreviewWholeClass(
                final ReportPeriod period, final String gradeId,
                final String streamId, final ReportOrder order) {
            preview(new Work<ReportRepository.Bundle>() {
                @Override public ReportRepository.Bundle run()
                        throws Exception {
                    return repository.wholeClass(period, gradeId, streamId,
                            options(period, gradeId, streamId), order);
                }
            }, "report-cards-" + label(streamLabels, streamId, "class"),
                    "Report cards - "
                            + label(streamLabels, streamId, "class"));
        }

        /**
         * In-app sheet preview before any download: builds the same
         * bundle the PDF writer uses, writes no file. Missing data
         * surfaces as the repository's honest message (no marks /
         * not synced), never a blank official-looking sheet.
         */
        private void preview(final Work<ReportRepository.Bundle> build,
                             final String fileStem, final String title) {
            if (repository == null) {
                view.showMessage("Report data is still loading. Try again "
                        + "in a moment.");
                return;
            }
            final int token = ++generationToken;
            previewBundle = null;
            generatedFile = null;
            generatedDisplayName = null;
            view.clearPreview();
            view.showMessage("Building sheet preview from records saved "
                    + "on this device...");
            run(new Work<ReportRepository.Bundle>() {
                @Override public ReportRepository.Bundle run()
                        throws Exception {
                    return build.run();
                }
            }, new Done<ReportRepository.Bundle>() {
                @Override public void onDone(
                        ReportRepository.Bundle bundle) {
                    if (discardIfStale(token, null)) return;
                    android.graphics.Bitmap logo = null;
                    try {
                        logo = android.graphics.BitmapFactory.decodeResource(
                                shell.context.getResources(),
                                com.mukuyujuniorschool.portal.R.drawable
                                        .mukuyu_school_brand);
                    } catch (Exception ignored) {
                        logo = null;
                    }
                    StringBuilder note = new StringBuilder();
                    note.append(bundle.periodLabel)
                            .append(". QR report links are not available "
                                    + "offline yet, so no QR box is shown.");
                    if (!positionsShown) {
                        note.append(" Class positions are not shown: "
                                + "this device cannot prove the whole "
                                + "class is saved on it.");
                    }
                    if (bundle.hasPendingChanges) {
                        note.append(" Some marks are still waiting to "
                                + "sync, so figures may change after "
                                + "syncing.");
                    }
                    previewBundle = bundle;
                    previewFileStem = fileStem;
                    previewTitle = title + " - " + bundle.periodLabel;
                    view.showSheetPreview(bundle, logo, note.toString());
                    view.showMessage("Preview ready. Download writes "
                            + "this sheet as a PDF from the same records.");
                }
            });
        }

        /**
         * Cohort completeness is asserted only when the completed
         * bootstrap manifest plus the account's scope prove the
         * whole cohort is on this device (CohortCompleteness);
         * otherwise positions are omitted and disclosed. A teacher
         * proves stream completeness only with a class-teacher
         * assignment for the exact target grade/stream in the
         * proved active year: assignments carry no year, so a
         * current assignment never proves a historical cohort,
         * and an assignment for another class proves nothing here.
         */
        private CohortCompleteness.Result evaluateCohort(
                ReportPeriod period, String gradeId, String streamId) {
            try {
                com.mukuyujuniorschool.portal.sync.SyncManifestStore.Manifest
                        manifest = new com.mukuyujuniorschool.portal.sync
                        .SyncManifestStore(shell.context)
                        .load(shell.accountId);
                if (manifest == null || database == null) {
                    return new CohortCompleteness.Result();
                }
                boolean activeYear = period != null
                        && CohortCompleteness.isActiveYear(period.yearId,
                                activeYearId(),
                                yearMarkedCurrent(period.yearId));
                if (!activeYear) {
                    // The bootstrap manifest proves the current
                    // scoped roster, not a historical cohort:
                    // placements may be partial and learners who
                    // have since left are absent. Positions for a
                    // past year are omitted and disclosed for
                    // every role, admin included, rather than
                    // computed over an unproved cohort.
                    return new CohortCompleteness.Result();
                }
                boolean classTeacher = false;
                for (com.mukuyujuniorschool.portal.structured.AssignmentEntity
                        assignment : database.accountDao()
                        .assignmentsForStaff(shell.accountId, shell.accountId)) {
                    if (CohortCompleteness.isExactClassTeacherAssignment(
                            assignment.kind, assignment.gradeId,
                            assignment.streamId, gradeId, streamId,
                            activeYear)) {
                        classTeacher = true;
                        break;
                    }
                }
                return CohortCompleteness.evaluate(shell.role,
                        manifest.pagesComplete, manifest.countsSatisfied(),
                        manifest.counts.get("learners"),
                        database.learnerDao().learnerCount(shell.accountId),
                        classTeacher);
            } catch (Exception ignored) {
                return new CohortCompleteness.Result();
            }
        }

        private String activeYearId() {
            com.mukuyujuniorschool.portal.structured.SchoolProfileEntity
                    profile = database.structureDao()
                    .schoolProfile(shell.accountId);
            return profile == null ? null : profile.activeYearId;
        }

        private boolean yearMarkedCurrent(String yearId) {
            for (com.mukuyujuniorschool.portal.structured
                    .AcademicYearEntity year
                    : database.structureDao().years(shell.accountId)) {
                if (yearId != null && yearId.equals(year.id)) {
                    return year.isCurrent;
                }
            }
            return false;
        }

        private ReportRepository.Options options(ReportPeriod period,
                                                 String gradeId,
                                                 String streamId) {
            ReportRepository.Options options = new ReportRepository.Options();
            CohortCompleteness.Result cohort =
                    evaluateCohort(period, gradeId, streamId);
            options.streamCohortComplete = cohort.streamComplete;
            options.gradeCohortComplete = cohort.gradeComplete;
            positionsShown = cohort.streamComplete || cohort.gradeComplete;
            options.expectedStreamRosterCount = null;
            options.generatedAtLabel = new SimpleDateFormat(
                    "d MMM yyyy, HH:mm", Locale.UK).format(new Date());
            return options;
        }

        /**
         * Individual target = the learner's grade/stream for the
         * selected year (synced placement, or current class only
         * in the proved active year), never silently the current
         * class for a historical year. Unresolved target: no
         * teacher cohort assertion; the repository then refuses
         * the historical report honestly instead of substituting.
         */
        private ReportRepository.Options optionsForLearner(
                ReportPeriod period, String learnerId) {
            String gradeId = null;
            String streamId = null;
            try {
                if (database != null && period != null) {
                    String placementGradeId = null;
                    String placementStreamId = null;
                    for (com.mukuyujuniorschool.portal.structured
                            .LearnerYearPlacementEntity row
                            : database.v4Dao().placementsForYear(
                                    shell.accountId, period.yearId)) {
                        if (row.learnerId != null
                                && row.learnerId.equals(learnerId)) {
                            placementGradeId = row.gradeId;
                            placementStreamId = row.streamId;
                            break;
                        }
                    }
                    com.mukuyujuniorschool.portal.structured.LearnerEntity
                            learner = database.learnerDao().learner(
                                    shell.accountId, learnerId);
                    boolean activeYear = CohortCompleteness.isActiveYear(
                            period.yearId, activeYearId(),
                            yearMarkedCurrent(period.yearId));
                    String[] resolved = CohortCompleteness.resolvePlacement(
                            placementGradeId, placementStreamId,
                            learner == null ? null : learner.gradeId,
                            learner == null ? null : learner.streamId,
                            activeYear);
                    if (resolved != null) {
                        gradeId = resolved[0];
                        streamId = resolved[1];
                    }
                }
            } catch (Exception ignored) {
                gradeId = null;
                streamId = null;
            }
            return options(period, gradeId, streamId);
        }

        private void generate(final Work<ReportRepository.Bundle> build,
                              final String fileStem, final String title) {
            if (repository == null) {
                view.showMessage("Report data is still loading. Try again "
                        + "in a moment.");
                return;
            }
            final int token = ++generationToken;
            view.setReportReady(false);
            generatedFile = null;
            generatedDisplayName = null;
            previewBundle = null;
            view.clearPreview();
            view.showMessage("Generating report card from records saved "
                    + "on this device...");
            run(new Work<Generated>() {
                @Override public Generated run() throws Exception {
                    ReportRepository.Bundle bundle = build.run();
                    File file = ReportFileActions.reportFile(
                            shell.context, fileStem + ".pdf");
                    int pages = ReportPdfWriter.write(bundle, file, null, shell.context);
                    Generated out = new Generated();
                    out.file = file;
                    out.pages = pages;
                    out.periodLabel = bundle.periodLabel;
                    out.hasPendingChanges = bundle.hasPendingChanges;
                    out.learners = bundle.toRender.size();
                    return out;
                }
            }, new Done<Generated>() {
                @Override public void onDone(Generated generated) {
                    if (discardIfStale(token, generated.file)) return;
                    generatedFile = generated.file;
                    generatedDisplayName = ReportFileActions
                            .sanitiseFileName(fileStem + ".pdf");
                    generatedTitle = title + " - " + generated.periodLabel;
                    generatedPending = generated.hasPendingChanges;
                    view.setReportReady(true);
                    StringBuilder message = new StringBuilder();
                    message.append("Report card ready: ")
                            .append(generated.learners)
                            .append(generated.learners == 1
                                    ? " learner, " : " learners, ")
                            .append(generated.pages)
                            .append(generated.pages == 1
                                    ? " page, " : " pages, ")
                            .append(generated.periodLabel).append(".");
                    if (!positionsShown) {
                        message.append(" Class positions are not shown: "
                                + "this device cannot prove the whole "
                                + "class is saved on it.");
                    }
                    if (generated.hasPendingChanges) {
                        message.append(" Some marks on this card are still "
                                + "waiting to sync, so figures may change "
                                + "after syncing.");
                    }
                    view.showMessage(message.toString());
                }
            });
        }

        private static final class Generated {
            File file;
            int pages;
            int learners;
            String periodLabel;
            boolean hasPendingChanges;
        }

        @Override public void onPreviewShare() {
            previewAction(new Runnable() {
                @Override public void run() { onShare(); }
            });
        }

        @Override public void onPreviewPrint() {
            previewAction(new Runnable() {
                @Override public void run() { onPrint(); }
            });
        }

        @Override public void onPreviewDownload() {
            previewAction(new Runnable() {
                @Override public void run() { onSaveToDownloads(); }
            });
        }

        /**
         * Share/Print/Download from the preview card: write the
         * previewed bundle's PDF (same ops as the sheet on screen),
         * then run the existing file action on it.
         */
        private void previewAction(final Runnable action) {
            if (previewBundle == null) {
                view.showMessage("Preview a sheet first, then share, "
                        + "print or download it.");
                return;
            }
            final ReportRepository.Bundle bundle = previewBundle;
            final String fileStem = previewFileStem;
            final String title = previewTitle;
            final int token = generationToken;
            view.showMessage("Preparing this sheet as a PDF...");
            run(new Work<File>() {
                @Override public File run() throws Exception {
                    File file = ReportFileActions.reportFile(
                            shell.context, fileStem + ".pdf");
                    ReportPdfWriter.write(bundle, file, null,
                            shell.context);
                    return file;
                }
            }, new Done<File>() {
                @Override public void onDone(File file) {
                    if (discardIfStale(token, file)) return;
                    generatedFile = file;
                    generatedDisplayName = ReportFileActions
                            .sanitiseFileName(fileStem + ".pdf");
                    generatedTitle = title;
                    generatedPending = bundle.hasPendingChanges;
                    view.setReportReady(true);
                    action.run();
                }
            });
        }

        private int attendanceSequence;

        @Override public void onLoadAttendance(
                final String learnerId, final String yearId,
                final String termId) {
            final int sequence = ++attendanceSequence;
            if (repository == null) {
                // Database still loading: retry once it arrives via
                // loadLearners -> view refresh is not guaranteed, so
                // fail closed (save stays disabled).
                view.attendanceLoadFailed(learnerId, yearId, termId);
                return;
            }
            final ReportRepository.AttendanceNote[] holder =
                    new ReportRepository.AttendanceNote[1];
            final boolean[] failed = new boolean[1];
            shell.gateway.runBackground(new Runnable() {
                @Override public void run() {
                    try {
                        holder[0] = repository.attendanceNote(learnerId,
                                yearId, termId);
                    } catch (Exception e) {
                        failed[0] = true;
                    }
                }
            }, new ShellDataGateway.Callback<Boolean>() {
                @Override public void onResult(Boolean ignored) {
                    if (sequence != attendanceSequence) return;
                    if (failed[0]) {
                        view.attendanceLoadFailed(learnerId, yearId,
                                termId);
                        return;
                    }
                    ReportRepository.AttendanceNote note = holder[0];
                    view.showAttendance(learnerId, yearId, termId,
                            note == null ? null : note.daysPresent,
                            note == null ? null : note.daysExpected,
                            note == null ? null : note.conduct,
                            note == null ? null : note.comment);
                }
                @Override public void onError(String message) {
                    if (sequence == attendanceSequence) {
                        view.attendanceLoadFailed(learnerId, yearId,
                                termId);
                    }
                }
            });
        }

        @Override public void onSaveAttendance(
                final String learnerId, final String yearId,
                final String termId, final Integer daysPresent,
                final Integer daysExpected, final String conduct,
                final String comment) {
            run(new Work<Boolean>() {
                @Override public Boolean run() throws Exception {
                    repository.saveAttendance(learnerId, yearId, termId,
                            daysPresent, daysExpected, conduct, comment);
                    return Boolean.TRUE;
                }
            }, new Done<Boolean>() {
                @Override public void onDone(Boolean value) {
                    // Any preview/PDF built before this save now
                    // shows stale attendance: drop it so Share/
                    // Print/Download cannot send the old sheet.
                    generationToken++;
                    previewBundle = null;
                    generatedFile = null;
                    generatedDisplayName = null;
                    view.clearPreview();
                    view.showMessage("Attendance and conduct saved on "
                            + "this device and queued to sync.");
                }
            });
        }

        @Override public void onPreview() {
            if (!requireGenerated()) return;
            start(ReportFileActions.previewIntent(
                    shell.context, generatedFile),
                    "The report preview could not be opened.");
        }

        @Override public void onOpen() {
            if (!requireGenerated()) return;
            start(ReportFileActions.openIntent(
                    shell.context, generatedFile),
                    "No PDF viewer was found on this device. Use Preview "
                            + "or Save to Downloads instead.");
        }

        private void notePending(String action) {
            if (generatedPending) {
                view.showMessage(action + " Note: some records on "
                        + "this card are still waiting to sync, so "
                        + "figures may change after syncing.");
            }
        }

        @Override public void onShare() {
            if (!requireGenerated()) return;
            notePending("Sharing report card.");
            start(ReportFileActions.shareIntent(
                    shell.context, generatedFile, generatedTitle),
                    "Sharing is not available on this device.");
        }

        @Override public void onPrint() {
            if (!requireGenerated()) return;
            notePending("Printing report card.");
            try {
                ReportFileActions.print(
                        shell.context, generatedFile, generatedTitle);
            } catch (Exception e) {
                view.showMessage(messageOf(e,
                        "Printing is not available on this device."));
            }
        }

        @Override public void onSaveToDownloads() {
            if (!requireGenerated()) return;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                    && shell.context.checkSelfPermission(
                            Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            != PackageManager.PERMISSION_GRANTED) {
                if (shell.context instanceof Activity) {
                    ((Activity) shell.context).requestPermissions(
                            new String[]{
                                    Manifest.permission
                                            .WRITE_EXTERNAL_STORAGE},
                            REQUEST_WRITE_DOWNLOADS);
                    view.showMessage("Allow storage access, then tap Save "
                            + "to Downloads again.");
                } else {
                    view.showMessage("Storage permission is needed to save "
                            + "to Downloads on this device.");
                }
                return;
            }
            final File source = generatedFile;
            final String name = generatedDisplayName == null
                    ? "report-card.pdf" : generatedDisplayName;
            run(new Work<Boolean>() {
                @Override public Boolean run() throws Exception {
                    ReportFileActions.saveToDownloads(
                            shell.context, source, name);
                    return Boolean.TRUE;
                }
            }, new Done<Boolean>() {
                @Override public void onDone(Boolean value) {
                    view.showMessage("Saved to Downloads/"
                            + ReportFileActions.DOWNLOADS_SUBFOLDER + "/"
                            + name + "."
                            + (generatedPending
                            ? " Note: some records on this card are "
                            + "still waiting to sync, so figures may "
                            + "change after syncing." : ""));
                }
            });
        }

        @Override public void onSaveAs() {
            // Honest gap, not a fake picker: no activity-result channel
            // reaches this module, so a chosen destination could never
            // receive the file. See class doc.
            view.showMessage("Save as is not available in the app yet. "
                    + "Use Save to Downloads, then move the file from "
                    + "there if needed.");
        }

        // ------------------------------------------------------ helpers

        private boolean requireGenerated() {
            if (generatedFile != null && generatedFile.exists()) return true;
            view.showMessage("Generate a report card first.");
            view.setReportReady(false);
            return false;
        }

        private void start(android.content.Intent intent, String failure) {
            try {
                shell.context.startActivity(intent);
            } catch (ActivityNotFoundException e) {
                view.showMessage(failure);
            } catch (Exception e) {
                view.showMessage(failure);
            }
        }

        private static String label(Map<String, String> labels, String id,
                                    String fallback) {
            String label = id == null ? null : labels.get(id);
            return label == null || label.trim().isEmpty() ? fallback : label;
        }

        private <T> void run(final Work<T> work, final Done<T> done) {
            if (busy) {
                view.showMessage("Please wait for the current action to "
                        + "finish.");
                return;
            }
            busy = true;
            final Object[] result = new Object[1];
            final Exception[] failure = new Exception[1];
            shell.gateway.runBackground(new Runnable() {
                @Override public void run() {
                    try {
                        result[0] = work.run();
                    } catch (Exception e) {
                        failure[0] = e;
                    }
                }
            }, new ShellDataGateway.Callback<Boolean>() {
                @Override public void onResult(Boolean ignored) {
                    busy = false;
                    if (failure[0] != null) {
                        view.showMessage(messageOf(failure[0],
                                "Something went wrong. No report was "
                                        + "generated."));
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    T value = (T) result[0];
                    done.onDone(value);
                }
                @Override public void onError(String message) {
                    busy = false;
                    view.showMessage(message);
                }
            });
        }

        private static String messageOf(Exception failure, String fallback) {
            String message = failure.getMessage();
            return message == null || message.trim().isEmpty()
                    ? fallback : message;
        }
    }

    private static View messageView(final ShellModuleContext shell,
                                    String title, String body,
                                    final String routeKey) {
        Context context = shell.context;
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * context.getResources()
                .getDisplayMetrics().density);
        column.setPadding(pad, pad, pad, pad);
        TextView heading = new TextView(context);
        heading.setText(title);
        heading.setTextSize(20);
        column.addView(heading);
        TextView text = new TextView(context);
        text.setText(body);
        column.addView(text);
        if (shell.online && shell.navigator != null) {
            Button portal = new Button(context);
            portal.setText("Open in school portal");
            portal.setMinHeight(Math.round(48 * context.getResources()
                    .getDisplayMetrics().density));
            portal.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    shell.navigator.openPortal(routeKey);
                }
            });
            column.addView(portal);
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(column);
        return scroll;
    }
}
