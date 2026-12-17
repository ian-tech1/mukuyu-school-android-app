package com.mukuyujuniorschool.portal;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class OfflineModuleFormatterTest {
    @Test
    public void messagesAreReadOnlyAndIncludeFreshness() {
        List<String> lines = OfflineModuleFormatter.messages(
            "{\"savedAt\":\"2026-12-11T10:00:00Z\",\"data\":[{\"title\":\"Term newsletter\",\"body\":\"Welcome\",\"createdAt\":\"2026-12-10\"}]}",
            "Newsletter inbox");
        assertTrue(lines.get(0).contains("saved 2026-12-11T10:00:00Z"));
        assertTrue(lines.get(0).contains("read-only"));
        assertTrue(lines.toString().contains("Term newsletter"));
    }

    @Test
    public void missingAndMalformedModulesFailClosed() {
        assertEquals("No general School Services cache is available.", OfflineModuleFormatter.schoolServices(null).get(0));
        assertEquals("Parent Feedback is not cached on this phone.",
            OfflineModuleFormatter.messages("not-json", "Parent Feedback").get(0));
        assertEquals(0, OfflineModuleFormatter.pendingFeedbackCount(null));
    }

    @Test
    public void feedbackQueueCountUsesOnlyArrayData() {
        assertEquals(2, OfflineModuleFormatter.pendingFeedbackCount(
            "{\"savedAt\":\"2026-12-11T10:00:00Z\",\"data\":[{\"feedbackId\":\"a\"},{\"feedbackId\":\"b\"}]}") );
        assertEquals(0, OfflineModuleFormatter.pendingFeedbackCount(
            "{\"savedAt\":\"2026-12-11T10:00:00Z\",\"data\":{}}"));
    }
}
