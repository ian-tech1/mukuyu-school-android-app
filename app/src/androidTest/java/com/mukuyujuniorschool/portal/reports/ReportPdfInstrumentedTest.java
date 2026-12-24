package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.ParentLinkEntity;
import com.mukuyujuniorschool.portal.structured.SchoolProfileEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Offline report PDF on device/emulator (PdfDocument is framework
 * code, so this cannot be a JVM unit test): individual and whole-class
 * PDFs are real files with a %PDF header and renderable pages, and an
 * unavailable period produces an error and no file.
 */
@RunWith(AndroidJUnit4.class)
public final class ReportPdfInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    private MukuyuNativeDatabase db;
    private ReportRepository repository;
    private ReportPeriod period;
    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries().build();
        repository = new ReportRepository(db, ACCOUNT, new ReportFlags(true));
        period = new ReportPeriod("y1", "t1", Arrays.asList("cat1", "cat2"));
        seed("teacher");
    }

    @After
    public void tearDown() { if (db != null) db.close(); }

    private void meta(SyncMeta row) {
        row.schoolId = "school1";
        row.accountId = ACCOUNT;
        row.syncState = "clean";
    }

    private void seed(String role) {
        GradeEntity grade = new GradeEntity();
        grade.id = "g1"; grade.name = "Grade 7"; meta(grade);
        db.structureDao().upsertGrades(Collections.singletonList(grade));
        StreamEntity stream = new StreamEntity();
        stream.id = "st1"; stream.gradeId = "g1"; stream.name = "East"; meta(stream);
        db.structureDao().upsertStreams(Collections.singletonList(stream));
        for (String[] subject : new String[][]{
                {"maths", "Mathematics"}, {"eng", "English"}}) {
            SubjectEntity row = new SubjectEntity();
            row.id = subject[0]; row.name = subject[1]; row.isActive = true; meta(row);
            db.structureDao().upsertSubjects(Collections.singletonList(row));
        }
        for (String[] exam : new String[][]{{"cat1", "CAT 1"}, {"cat2", "CAT 2"}}) {
            ExamEntity row = new ExamEntity();
            row.id = exam[0]; row.name = exam[1]; row.isActive = true; meta(row);
            db.structureDao().upsertExams(Collections.singletonList(row));
        }
        AcademicYearEntity year = new AcademicYearEntity();
        year.id = "y1"; year.name = "2026"; year.isCurrent = true; meta(year);
        db.structureDao().upsertYears(Collections.singletonList(year));
        TermEntity term = new TermEntity();
        term.id = "t1"; term.name = "Term 1"; meta(term);
        db.structureDao().upsertTerms(Collections.singletonList(term));
        SchoolProfileEntity profile = new SchoolProfileEntity();
        profile.id = "1"; profile.name = "Mukuyu Junior School";
        profile.motto = "Test motto"; profile.activeYearId = "y1";
        meta(profile);
        db.structureDao().upsertSchoolProfile(profile);
        for (String[] learner : new String[][]{
                {"l1", "AMINA TEST", "MKS-2026-00001"},
                {"l2", "BARAKA TEST", "MKS-2026-00002"}}) {
            LearnerEntity row = new LearnerEntity();
            row.id = learner[0]; row.fullName = learner[1];
            row.admissionNumber = learner[2]; row.gender = "FEMALE";
            row.gradeId = "g1"; row.streamId = "st1"; row.status = "active";
            meta(row);
            db.learnerDao().upsertLearner(row);
        }
        mark("l1", "maths", "cat1", 80);
        mark("l1", "maths", "cat2", 60);
        mark("l1", "eng", "cat1", 90);
        mark("l2", "maths", "cat1", 50);
        AccountProfileEntity account = new AccountProfileEntity();
        account.id = ACCOUNT; account.fullName = "Teacher One";
        account.role = role; meta(account);
        db.accountDao().upsertAccountProfile(account);
    }

    private void mark(String learner, String subject, String exam, double score) {
        MarkEntity row = new MarkEntity();
        row.learnerId = learner; row.subjectId = subject; row.examId = exam;
        row.yearId = "y1"; row.termId = "t1"; row.score = score;
        row.status = "recorded"; row.gradeId = "g1"; row.streamId = "st1";
        meta(row);
        db.marksDao().upsertMark(row);
    }

    private void setRole(String role) {
        AccountProfileEntity account = new AccountProfileEntity();
        account.id = ACCOUNT; account.fullName = "Teacher One";
        account.role = role; meta(account);
        db.accountDao().upsertAccountProfile(account);
    }

    private ReportRepository.Options completeOptions() {
        ReportRepository.Options options = new ReportRepository.Options();
        options.streamCohortComplete = true;
        options.gradeCohortComplete = true;
        options.expectedStreamRosterCount = 2;
        options.generatedAtLabel = "Generated 18 Dec 2026";
        return options;
    }

    private void assertRealPdf(File file, int expectedPages) throws Exception {
        assertTrue("PDF file must exist", file.exists());
        // Match ReportPdfWriter.verifyPdf's floor. The %PDF header and
        // PdfRenderer page-count checks below are the real proof; an
        // arbitrary 1000-byte floor is Skia/API-level dependent (font
        // subsetting and stream compression vary by Android version)
        // and can fail a perfectly renderable report on API 23.
        assertTrue("PDF must be non-trivial, was " + file.length(),
                file.length() > 200);
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] header = new byte[4];
            assertEquals(4, in.read(header));
            assertEquals("%PDF", new String(header, "UTF-8"));
        } finally {
            in.close();
        }
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                file, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(descriptor);
        try {
            assertEquals(expectedPages, renderer.getPageCount());
        } finally {
            renderer.close();
            descriptor.close();
        }
    }

    @Test
    public void individualReportPdfIsRealFile() throws Exception {
        ReportRepository.Bundle bundle =
                repository.individual(period, "l1", completeOptions());
        assertEquals(80.0, bundle.toRender.get(0).avgMean, 0.001);
        assertEquals(Integer.valueOf(1), bundle.toRender.get(0).streamPosition);
        File file = ReportFileActions.reportFile(context, "amina-test-report.pdf");
        int pages = ReportPdfWriter.write(bundle, file, null);
        assertEquals(1, pages);
        assertRealPdf(file, 1);
    }

    @Test
    public void wholeClassReportPdfHasPagePerLearner() throws Exception {
        ReportRepository.Bundle bundle =
                repository.wholeClass(period, "g1", "st1", completeOptions());
        assertEquals(2, bundle.toRender.size());
        File file = ReportFileActions.reportFile(context, "grade7-east-reports.pdf");
        int pages = ReportPdfWriter.write(bundle, file, null);
        assertEquals(2, pages);
        assertRealPdf(file, 2);
    }

    @Test
    public void unavailablePeriodErrorsAndWritesNoFile() throws Exception {
        // Explicit period with no marks for this learner (e.g. a future
        // term): honest error, never an empty official-looking PDF.
        ReportPeriod emptyPeriod =
                new ReportPeriod("y1", "t1", Collections.singletonList("cat2"));
        File file = ReportFileActions.reportFile(context, "should-not-exist.pdf");
        if (file.exists()) file.delete();
        try {
            ReportRepository.Bundle bundle =
                    repository.individual(emptyPeriod, "l2", completeOptions());
            ReportPdfWriter.write(bundle, file, null);
            fail("learner with no marks in the period must be unavailable");
        } catch (ReportUnavailableException expected) {
            // expected
        }
        assertFalse(file.exists());

        try {
            repository.individual(
                    new ReportPeriod("y2099", "t1", Arrays.asList("cat1")),
                    "l1", completeOptions());
            fail("unknown year must be unavailable, not substituted");
        } catch (ReportUnavailableException expected) {
            // expected
        }
    }

    @Test
    public void parentSeesOnlyLinkedChildAndNoWholeClass() throws Exception {
        // Change only the account role. Re-running seed() here would
        // re-upsert the whole grade/stream/subject/exam/year/term/
        // learner graph while marks already reference it, exercising
        // Room's insert-or-update fallback against FK RESTRICT parents
        // for no assertion benefit.
        setRole("parent");
        ParentLinkEntity link = new ParentLinkEntity();
        link.learnerId = "l1"; link.relationship = "mother"; meta(link);
        db.learnerDao().upsertParentLinks(Collections.singletonList(link));
        ReportRepository.Options options = new ReportRepository.Options();
        ReportRepository.Bundle own = repository.individual(period, "l1", options);
        // Cohort on a parent device is incomplete: no invented position.
        assertEquals(null, own.toRender.get(0).streamPosition);
        try {
            repository.individual(period, "l2", options);
            fail("parent must not report on an unlinked learner");
        } catch (SecurityException expected) {
            // expected
        }
        try {
            repository.wholeClass(period, "g1", "st1", options);
            fail("whole-class reports are staff-only");
        } catch (SecurityException expected) {
            // expected
        }
    }

    @Test
    public void enrolledDeviceHealsReportFlag() {
        Context context = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();
        context.getSharedPreferences(ReportFlags.PREFS,
                Context.MODE_PRIVATE).edit().clear().commit();
        // Not enrolled: flag stays off, nothing self-enables.
        assertFalse(ReportFlags.forEnrolledDevice(context, false, ACCOUNT)
                .reportPdfEnabled());
        // Enrolled (verified bootstrap) but flag never wired:
        // heals on and persists, so offline results open.
        assertTrue(ReportFlags.forEnrolledDevice(context, true, ACCOUNT)
                .reportPdfEnabled());
        assertTrue(ReportFlags.fromContext(context, ACCOUNT)
                .reportPdfEnabled());
    }

    @Test
    public void disabledFlagRefusesGeneration() throws Exception {
        ReportRepository disabled =
                new ReportRepository(db, ACCOUNT, ReportFlags.disabled());
        try {
            disabled.individual(period, "l1", completeOptions());
            fail("flag off must refuse");
        } catch (IllegalStateException expected) {
            // expected
        }
    }
}
