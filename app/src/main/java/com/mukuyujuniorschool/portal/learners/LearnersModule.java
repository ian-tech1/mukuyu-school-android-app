package com.mukuyujuniorschool.portal.learners;

import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import com.mukuyujuniorschool.portal.shell.ShellDataGateway;
import com.mukuyujuniorschool.portal.shell.ShellModuleContext;
import com.mukuyujuniorschool.portal.shell.ShellTabModule;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import java.util.ArrayList;
import java.util.List;

/**
 * Shell adapter for the native learners tab (loaded reflectively by
 * ShellExternalModules at exactly this class name). Wires
 * {@link LearnersView} to {@link LearnerRepository} over the structured
 * database handed out by the shell gateway; every repository call runs
 * on the gateway's background executor and results are delivered back
 * on the main thread by the gateway callback.
 *
 * <p>Flag/read-only contract:
 * <ul>
 *   <li>Not enrolled (no account/gateway): honest message, portal
 *       fallback when online. No fake list.</li>
 *   <li>{@link LearnerFlags} off, shell read-only routing
 *       (native_readonly_offline while offline), or a parent/student
 *       account: search/detail still work against the replica, the
 *       register/edit/archive form is hidden, and this adapter refuses
 *       writes before they reach the repository (which refuses too).</li>
 *   <li>Writes additionally require the repository's per-stream policy
 *       (admin or class teacher); a refusal is shown verbatim.</li>
 * </ul>
 *
 * <p>Known view-contract gap: LearnersView has no grade-change
 * callback, so the stream spinner is filled with every stream on the
 * device labelled "Grade - Stream" and LearnerRepository validates
 * that the chosen stream belongs to the chosen grade. That keeps
 * register/edit genuinely usable without inventing a selection.
 */
public final class LearnersModule implements ShellTabModule {
    /** Public no-argument constructor required by the shell loader. */
    public LearnersModule() { }

    private interface Work<T> { T run() throws Exception; }
    private interface Done<T> { void onDone(T value); }

    @Override
    public View createView(final ShellModuleContext shell) {
        if (!shell.enrolled()) {
            return messageView(shell, "Learners",
                    "Offline mode is not set up on this device yet. Sign in "
                            + "online and finish offline setup before relying "
                            + "on learner records without internet.",
                    "learners");
        }
        final LearnerFlags flags = LearnerFlags.fromContext(shell.context);
        final boolean staff = "super_admin".equals(shell.role)
                || "admin".equals(shell.role) || "teacher".equals(shell.role);
        final boolean writesEnabled =
                flags.learnersCrudEnabled() && !shell.readOnly && staff;

        final LearnersView view = new LearnersView(shell.context);
        view.setAdminCards("super_admin".equals(shell.role)
                        || "admin".equals(shell.role),
                "super_admin".equals(shell.role));
        view.setReadOnly(!writesEnabled);
        if (!flags.learnersCrudEnabled()) {
            view.showMessage("Learner records on this device (read-only). "
                    + "Registering and editing learners in the app is not "
                    + "enabled on this device yet.");
        } else if (shell.readOnly) {
            view.showMessage("You are offline in read-only mode, so learner "
                    + "records cannot be changed right now.");
        } else if (!staff) {
            view.showMessage("Your linked learner records on this device.");
        } else {
            view.showMessage(LearnersView.LOADING_MESSAGE);
        }

        final Session session = new Session(shell, view, writesEnabled);
        view.setListener(session);
        session.loadOptionsAndInitialSearch();
        return view;
    }

    /** One tab instance: repository handle plus in-flight guard. */
    private static final class Session implements LearnersView.Listener {
        private final ShellModuleContext shell;
        private final LearnersView view;
        private final boolean writesEnabled;
        private LearnerRepository repository;
        private boolean busy;
        private String lastQuery = "";
        private static final int PAGE_SIZE = 50;
        private int rosterLoaded;
        private int rosterTotal;
        private String rosterYear;
        private String rosterGradeId;
        private String rosterStreamId;
        private int archivedLoaded;
        private int archivedTotal;
        private String archivedQuery = "";
        // Read pages run on a multi-thread gateway pool and can
        // land out of order. Only the latest search of each list
        // may bind; an in-flight page also blocks a duplicate
        // "Show more" tap, which would otherwise fetch the same
        // offset twice and then skip a whole page.
        private int rosterRequest;
        private boolean rosterLoading;
        private int archivedRequest;
        private boolean archivedLoading;

        Session(ShellModuleContext shell, LearnersView view,
                boolean writesEnabled) {
            this.shell = shell;
            this.view = view;
            this.writesEnabled = writesEnabled;
        }

        void loadOptionsAndInitialSearch() {
            shell.gateway.loadStructure(
                    new ShellDataGateway.Callback<ShellDataGateway.Structure>() {
                        @Override public void onResult(
                                ShellDataGateway.Structure structure) {
                            List<LearnersView.Option> grades =
                                    new ArrayList<LearnersView.Option>();
                            if (structure.grades != null) {
                                for (ShellDataGateway.Option grade
                                        : structure.grades) {
                                    grades.add(new LearnersView.Option(
                                            grade.id, grade.label));
                                }
                            }
                            view.setGrades(grades);
                            loadAllStreams(structure.grades);
                        }
                        @Override public void onError(String message) {
                            view.showMessage(message);
                        }
                    });
            shell.gateway.loadDatabase(
                    new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                        @Override public void onResult(MukuyuNativeDatabase db) {
                            repository = new LearnerRepository(db,
                                    shell.accountId, shell.schoolId,
                                    LearnerFlags.fromContext(shell.context));
                            search("");
                            if ("super_admin".equals(shell.role)) {
                                refreshArchived("");
                            }
                        }
                        @Override public void onError(String message) {
                            view.showMessage(message);
                        }
                    });
        }

        /**
         * Every stream on the device, labelled with its grade, because
         * the view cannot tell the host when the grade spinner changes.
         * The repository rejects a stream that is not in the chosen
         * grade, so a mismatched pair can never be saved.
         */
        private void loadAllStreams(
                final List<ShellDataGateway.Option> grades) {
            final List<LearnersView.Option> streams =
                    new ArrayList<LearnersView.Option>();
            if (grades == null || grades.isEmpty()) {
                view.setStreams(streams);
                return;
            }
            final int[] remaining = new int[]{grades.size()};
            for (final ShellDataGateway.Option grade : grades) {
                shell.gateway.loadStreams(grade.id,
                        new ShellDataGateway.Callback<
                                List<ShellDataGateway.Option>>() {
                            @Override public void onResult(
                                    List<ShellDataGateway.Option> rows) {
                                if (rows != null) {
                                    for (ShellDataGateway.Option stream
                                            : rows) {
                                        streams.add(new LearnersView.Option(
                                                stream.id,
                                                grade.label + " - "
                                                        + stream.label));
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

        // ---------------------------------------------------- listener

        @Override public void onSearch(String query) {
            search(query == null ? "" : query);
        }

        @Override public void onOpenLearner(final String learnerId) {
            run(new Work<LearnerRepository.Detail>() {
                @Override public LearnerRepository.Detail run() {
                    return repository.detail(learnerId);
                }
            }, new Done<LearnerRepository.Detail>() {
                @Override public void onDone(LearnerRepository.Detail detail) {
                    if (detail != null && detail.summary != null) {
                        shell.selection.learnerId = detail.summary.id;
                        shell.selection.learnerLabel = detail.summary.fullName;
                        if (detail.summary.gradeId != null) {
                            shell.selection.gradeId = detail.summary.gradeId;
                            shell.selection.gradeLabel = detail.summary.gradeName;
                        }
                        if (detail.summary.streamId != null) {
                            shell.selection.streamId = detail.summary.streamId;
                            shell.selection.streamLabel =
                                    detail.summary.streamName;
                        }
                    }
                    view.showDetail(detail);
                }
            });
        }

        @Override public void onRegister(final LearnerInput input,
                                         final GuardianInput guardian,
                                         final boolean confirmNotDuplicate) {
            if (!requireWrites()) return;
            run(new Work<LearnerRepository.SaveResult>() {
                @Override public LearnerRepository.SaveResult run()
                        throws Exception {
                    return repository.register(input, guardian,
                            confirmNotDuplicate);
                }
            }, new Done<LearnerRepository.SaveResult>() {
                @Override public void onDone(
                        LearnerRepository.SaveResult result) {
                    view.clearForm();
                    view.showMessage(result.admissionAssignedOnSync
                            ? "Learner saved on this device. The admission "
                                    + "number will be assigned when it syncs."
                            : "Learner saved on this device and queued to sync.");
                    searchThenOpen(result.learnerId);
                }
            });
        }

        @Override public void onEdit(final String learnerId,
                                     final LearnerInput input,
                                     final GuardianInput guardian) {
            if (!requireWrites()) return;
            run(new Work<LearnerRepository.SaveResult>() {
                @Override public LearnerRepository.SaveResult run()
                        throws Exception {
                    return repository.edit(learnerId, input, guardian);
                }
            }, new Done<LearnerRepository.SaveResult>() {
                @Override public void onDone(
                        LearnerRepository.SaveResult result) {
                    view.showMessage("Changes saved on this device and "
                            + "queued to sync.");
                    searchThenOpen(result.learnerId);
                }
            });
        }

        @Override public void onArchive(final String learnerId) {
            if (!requireWrites()) return;
            // Archiving is destructive locally and queues a tombstone;
            // never do it on a single tap without confirmation.
            PortalUi.showPortalDialog(PortalUi.portalDialog(
                    shell.context, "Archive learner",
                    "Archive this learner? They will be removed "
                            + "from active lists on this device and the "
                            + "archive will be sent to the school system "
                            + "when this device syncs.", null)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Archive",
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(
                                        DialogInterface dialog, int which) {
                                    archiveConfirmed(learnerId);
                                }
                            }));
        }

        @Override public void onMoveLearner(final String learnerId,
                                            final int direction) {
            if (!requireWrites()) return;
            // Moving changes the learner's class; confirm first, the
            // repository then queues one outbox upsert atomically.
            PortalUi.showPortalDialog(PortalUi.portalDialog(
                    shell.context,
                    direction == LearnerMovePolicy.UP
                            ? "Move learner up" : "Move learner back",
                    direction == LearnerMovePolicy.UP
                            ? "Move this learner to the next grade, keeping "
                                    + "the same stream name? The move is "
                                    + "saved on this device and sent when "
                                    + "it syncs."
                            : "Move this learner back to the previous "
                                    + "grade, keeping the same stream "
                                    + "name? The move is saved on this "
                                    + "device and sent when it syncs.",
                    null)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(direction == LearnerMovePolicy.UP
                                    ? "Move up" : "Move back",
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(
                                        DialogInterface dialog, int which) {
                                    moveConfirmed(learnerId, direction);
                                }
                            }));
        }

        private void moveConfirmed(final String learnerId,
                                   final int direction) {
            run(new Work<LearnerRepository.MoveResult>() {
                @Override public LearnerRepository.MoveResult run() {
                    return repository.moveLearner(learnerId, direction);
                }
            }, new Done<LearnerRepository.MoveResult>() {
                @Override public void onDone(
                        LearnerRepository.MoveResult result) {
                    view.showMessage("Learner moved to "
                            + (result.gradeName == null
                                    ? "the new grade" : result.gradeName)
                            + (result.streamName == null
                                    ? "" : " " + result.streamName)
                            + " on this device and queued to sync.");
                    searchThenOpen(result.learnerId);
                }
            });
        }

        @Override public void onImport(final String pasteText,
                                       final String gradeId,
                                       final String streamId) {
            if (!requireWrites()) return;
            run(new Work<LearnerRepository.ImportResult>() {
                @Override public LearnerRepository.ImportResult run() {
                    LearnerImportParser.Result parsed =
                            LearnerImportParser.parse(pasteText);
                    return repository.importLearners(gradeId, streamId,
                            parsed);
                }
            }, new Done<LearnerRepository.ImportResult>() {
                @Override public void onDone(
                        LearnerRepository.ImportResult result) {
                    view.clearImport();
                    view.showMessage("Imported " + result.imported
                            + (result.imported == 1 ? " learner" : " learners")
                            + " into "
                            + (result.gradeName == null
                                    ? "the chosen grade" : result.gradeName)
                            + (result.streamName == null
                                    ? "" : " " + result.streamName)
                            + " on this device, queued to sync."
                            + (result.admissionAssignedOnSync > 0
                                    ? " Admission numbers for "
                                            + result.admissionAssignedOnSync
                                            + " will be assigned when it "
                                            + "syncs."
                                    : ""));
                    search(lastQuery);
                }
            });
        }

        @Override public void onBulkMove(final List<String> learnerIds,
                                         final String gradeId,
                                         final String streamId) {
            if (!requireWrites()) return;
            PortalUi.showPortalDialog(PortalUi.portalDialog(
                    shell.context, "Move selected learners",
                    "Move " + learnerIds.size()
                            + " selected learner(s) to the destination "
                            + "grade and stream? Existing marks will "
                            + "remain unchanged. The move is saved on "
                            + "this device and sent when it syncs.", null)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Move",
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(
                                        DialogInterface dialog, int which) {
                                    bulkMoveConfirmed(learnerIds, gradeId,
                                            streamId);
                                }
                            }));
        }

        private void bulkMoveConfirmed(final List<String> learnerIds,
                                       final String gradeId,
                                       final String streamId) {
            run(new Work<Integer>() {
                @Override public Integer run() {
                    return Integer.valueOf(repository.bulkMove(learnerIds,
                            gradeId, streamId));
                }
            }, new Done<Integer>() {
                @Override public void onDone(Integer moved) {
                    view.clearSelection();
                    view.showMessage(moved + " learner(s) moved on this "
                            + "device and queued to sync. Historical "
                            + "marks were preserved.");
                    search(lastQuery);
                }
            });
        }

        @Override public void onBulkArchive(
                final List<String> learnerIds) {
            if (!requireWrites()) return;
            PortalUi.showPortalDialog(PortalUi.portalDialog(
                    shell.context, "Archive selected learners",
                    "Archive " + learnerIds.size()
                            + " selected learner(s)? Their marks and "
                            + "admission records will be retained but "
                            + "hidden from active lists. The archive is "
                            + "saved on this device and sent when it "
                            + "syncs.", null)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Archive selected",
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(
                                        DialogInterface dialog, int which) {
                                    bulkArchiveConfirmed(learnerIds);
                                }
                            }));
        }

        private void bulkArchiveConfirmed(
                final List<String> learnerIds) {
            run(new Work<Integer>() {
                @Override public Integer run() {
                    return Integer.valueOf(
                            repository.bulkArchive(learnerIds));
                }
            }, new Done<Integer>() {
                @Override public void onDone(Integer archived) {
                    view.clearSelection();
                    view.showMessage(archived + " learner(s) archived "
                            + "on this device and queued to sync. "
                            + "Historical marks were retained.");
                    search(lastQuery);
                    refreshArchived("");
                }
            });
        }

        @Override public void onRestoreArchived(final String learnerId) {
            if (!requireWrites()) return;
            PortalUi.showPortalDialog(PortalUi.portalDialog(
                    shell.context, "Restore learner",
                    "Restore this learner to the active "
                            + "learner list?", null)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Restore learner",
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(
                                        DialogInterface dialog, int which) {
                                    restoreConfirmed(learnerId);
                                }
                            }));
        }

        private void restoreConfirmed(final String learnerId) {
            run(new Work<Boolean>() {
                @Override public Boolean run() {
                    repository.restoreArchived(learnerId);
                    return Boolean.TRUE;
                }
            }, new Done<Boolean>() {
                @Override public void onDone(Boolean value) {
                    view.showMessage("Learner restored on this device. "
                            + "Historical records were preserved.");
                    search(lastQuery);
                    refreshArchived("");
                }
            });
        }

        @Override public void onRefreshArchived(String query) {
            refreshArchived(query == null ? "" : query);
        }

        private void refreshArchived(final String query) {
            archivedQuery = query == null ? "" : query;
            archivedLoaded = 0;
            archivedRequest++;
            archivedLoading = false;
            loadArchivedPage(false);
        }

        @Override public void onLoadMoreArchived(String query) {
            // The view passes the current field text: if it no
            // longer matches the loaded list, this is a new
            // search, not the next page of the old one.
            String current = query == null ? "" : query;
            if (!current.equals(archivedQuery)) {
                refreshArchived(current);
                return;
            }
            if (archivedLoading) return;
            if (archivedTotal > 0
                    && archivedLoaded >= archivedTotal) return;
            loadArchivedPage(true);
        }

        private void loadArchivedPage(final boolean append) {
            if (repository == null || archivedLoading) return;
            archivedLoading = true;
            final int request = archivedRequest;
            final String query = archivedQuery;
            final int offset = append ? archivedLoaded : 0;
            // Read-only refresh runs beside the roster search, so it
            // must not trip the write busy-guard.
            final Object[] holder = new Object[1];
            shell.gateway.runBackground(new Runnable() {
                @Override public void run() {
                    try {
                        holder[0] = new Object[]{
                                repository.archivedLearners(query,
                                        PAGE_SIZE, offset),
                                Integer.valueOf(
                                        repository.countArchived(query))};
                    } catch (Exception failure) {
                        holder[0] = failure;
                    }
                }
            }, new ShellDataGateway.Callback<Boolean>() {
                @Override public void onResult(Boolean ignored) {
                    if (request != archivedRequest) return;
                    archivedLoading = false;
                    if (holder[0] instanceof Exception) {
                        showFailure((Exception) holder[0]);
                        return;
                    }
                    Object[] page = (Object[]) holder[0];
                    @SuppressWarnings("unchecked")
                    List<LearnerRepository.Summary> archived =
                            (List<LearnerRepository.Summary>) page[0];
                    archivedTotal = ((Integer) page[1]).intValue();
                    archivedLoaded = append
                            ? archivedLoaded + archived.size()
                            : archived.size();
                    if (append) {
                        view.appendArchived(archived, archivedTotal);
                    } else {
                        view.showArchived(archived, archivedTotal);
                    }
                }
                @Override public void onError(String message) {
                    if (request != archivedRequest) return;
                    archivedLoading = false;
                    view.showMessage(message);
                }
            });
        }

        private void archiveConfirmed(final String learnerId) {
            run(new Work<Boolean>() {
                @Override public Boolean run() {
                    repository.archive(learnerId);
                    return Boolean.TRUE;
                }
            }, new Done<Boolean>() {
                @Override public void onDone(Boolean value) {
                    view.clearForm();
                    view.showMessage("Learner archived on this device and "
                            + "queued to sync.");
                    search(lastQuery);
                    if ("super_admin".equals(shell.role)) {
                        refreshArchived("");
                    }
                }
            });
        }

        // ------------------------------------------------------ helpers

        private void search(final String query) {
            lastQuery = query;
            rosterYear = view.selectedYear();
            rosterGradeId = view.selectedGradeId();
            rosterStreamId = view.selectedStreamId();
            rosterLoaded = 0;
            // A new search supersedes any page still in flight;
            // its callback must not bind over this one.
            rosterRequest++;
            rosterLoading = false;
            loadRosterPage(false, null);
        }

        @Override public void onLoadMore() {
            if (rosterLoading) return;
            if (rosterTotal > 0 && rosterLoaded >= rosterTotal) return;
            loadRosterPage(true, null);
        }

        private void loadRosterPage(final boolean append,
                                    final String openLearnerId) {
            if (repository == null) {
                view.showMessage("Learner records are still loading. "
                        + "Try again in a moment.");
                return;
            }
            if (rosterLoading) return;
            rosterLoading = true;
            final int request = rosterRequest;
            final String query = lastQuery;
            final String year = rosterYear;
            final String gradeId = rosterGradeId;
            final String streamId = rosterStreamId;
            final int offset = append ? rosterLoaded : 0;
            // Read-only page beside the write busy-guard: a search
            // tapped while a save/search is running used to be
            // dropped with "please wait", leaving the roster
            // showing the previous filters. Latest search wins
            // via the request counter instead.
            final Object[] holder = new Object[1];
            shell.gateway.runBackground(new Runnable() {
                @Override public void run() {
                    try {
                        SearchPage page = new SearchPage();
                        page.yearOptions =
                                repository.cohortYearOptions();
                        page.results = repository.search(query, year,
                                gradeId, streamId, PAGE_SIZE, offset);
                        page.total = repository.countSearch(query,
                                year, gradeId, streamId);
                        holder[0] = page;
                    } catch (Exception failure) {
                        holder[0] = failure;
                    }
                }
            }, new ShellDataGateway.Callback<Boolean>() {
                @Override public void onResult(Boolean ignored) {
                    if (request != rosterRequest) return;
                    rosterLoading = false;
                    if (holder[0] instanceof Exception) {
                        showFailure((Exception) holder[0]);
                        return;
                    }
                    SearchPage page = (SearchPage) holder[0];
                    rosterTotal = page.total;
                    rosterLoaded = append
                            ? rosterLoaded + page.results.size()
                            : page.results.size();
                    view.clearLoadingMessage();
                    view.setYearOptions(page.yearOptions);
                    if (append) {
                        view.appendResults(page.results, page.total);
                    } else {
                        view.showResults(page.results, page.total);
                    }
                    if (openLearnerId != null) {
                        onOpenLearner(openLearnerId);
                    }
                }
                @Override public void onError(String message) {
                    if (request != rosterRequest) return;
                    rosterLoading = false;
                    view.showMessage(message);
                }
            });
        }

        /** Roster page plus the Year entries for the whole roster. */
        private static final class SearchPage {
            List<String> yearOptions;
            List<LearnerRepository.Summary> results;
            int total;
        }

        /** Refresh results, then reopen the saved learner (busy-safe). */
        private void searchThenOpen(final String learnerId) {
            rosterYear = view.selectedYear();
            rosterGradeId = view.selectedGradeId();
            rosterStreamId = view.selectedStreamId();
            rosterLoaded = 0;
            rosterRequest++;
            rosterLoading = false;
            loadRosterPage(false, learnerId);
        }

        private boolean requireWrites() {
            if (writesEnabled) return true;
            view.showMessage(shell.readOnly
                    ? "You are offline in read-only mode, so learner "
                            + "records cannot be changed right now."
                    : "Registering and editing learners in the app is not "
                            + "enabled for this account on this device yet.");
            return false;
        }

        /**
         * Repository work on the gateway background executor; the
         * callback (main thread) applies the result or shows the
         * repository's teacher-safe refusal. A possible-duplicate
         * refusal reveals the view's confirmation box instead of
         * failing silently.
         */
        private <T> void run(final Work<T> work, final Done<T> done) {
            if (repository == null) {
                view.showMessage("Learner records are still loading. "
                        + "Try again in a moment.");
                return;
            }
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
                        showFailure(failure[0]);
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

        private void showFailure(Exception failure) {
            if (failure instanceof LearnerRepository
                    .DuplicateLearnerException) {
                view.showDuplicateConfirmation(
                        ((LearnerRepository.DuplicateLearnerException)
                                failure).existingName);
                return;
            }
            String message = failure.getMessage();
            view.showMessage(message == null || message.trim().isEmpty()
                    ? "Something went wrong. Nothing was changed."
                    : message);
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
