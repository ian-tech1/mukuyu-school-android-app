package com.mukuyujuniorschool.portal.conflicts;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class ConflictPresenterTest {
    @Test
    public void differencesShowBothValuesAndSkipKeyFields() {
        List<String> lines = ConflictPresenter.differences(
                "{\"learnerId\":\"l1\",\"score\":74,\"status\":\"recorded\"}",
                "{\"learnerId\":\"l1\",\"score\":85,\"status\":\"recorded\"}");
        assertEquals(1, lines.size());
        assertEquals("score: yours 74, school system 85", lines.get(0));
    }

    @Test
    public void serverDeleteIsExplainedNotHidden() {
        List<String> lines = ConflictPresenter.differences("{\"score\":74}", null);
        assertTrue(lines.get(0).contains("deleted in the school system"));
    }

    @Test
    public void countsLineIsHonestWhenWorkIsWaiting() {
        assertEquals("Nothing waiting to send.", ConflictPresenter.countsLine(0, 0, 0, 0));
        String line = ConflictPresenter.countsLine(3, 1, 2, 1);
        assertTrue(line.contains("3 waiting to send"));
        assertTrue(line.contains("2 need your decision"));
        assertTrue(line.contains("1 blocked"));
    }

    @Test
    public void entityLabelsUseSchoolTerminology() {
        assertEquals("Mark", ConflictPresenter.entityLabel("marks"));
        assertEquals("Attendance", ConflictPresenter.entityLabel("daily_attendance"));
    }
}
