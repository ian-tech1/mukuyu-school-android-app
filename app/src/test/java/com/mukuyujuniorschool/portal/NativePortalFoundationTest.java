package com.mukuyujuniorschool.portal;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativePortalFoundationTest {
    private static final String BASE = "{\"me\":{\"id\":\"actor-1\",\"email\":\"teacher@example.test\",\"fullName\":\"Teacher One\",\"role\":\"teacher\",\"active\":true,\"isDeputy\":false,\"privStaff\":false},\"roleAccess\":{\"teacher\":{\"reports\":{\"view\":true},\"analysis\":{\"view\":true},\"marklists\":{\"view\":true},\"familyResults\":{\"view\":false}}}}";

    @Test
    public void parsesValidatedWorkspaceAndExposesTeacherViews() throws Exception {
        NativeWorkspaceDto workspace = NativeWorkspaceDto.parse(BASE);
        List<NativePortalTab> tabs = NativePortalTab.visibleTabs(workspace);
        assertEquals("actor-1", workspace.actorId);
        assertTrue(tabs.contains(NativePortalTab.OVERVIEW));
        assertTrue(tabs.contains(NativePortalTab.ANALYSIS));
        assertTrue(tabs.contains(NativePortalTab.REPORT_CARDS));
        assertTrue(tabs.contains(NativePortalTab.MARK_LISTS));
        assertTrue(tabs.contains(NativePortalTab.STUDENTS_PROGRESS));
        assertFalse(tabs.contains(NativePortalTab.STAFF));
        assertFalse(tabs.contains(NativePortalTab.MY_RESULTS));
        assertTrue(tabs.contains(NativePortalTab.UPDATES));
        assertEquals("Download / update app", NativePortalTab.UPDATES.title());
    }

    @Test
    public void rejectsMissingIdentityAndUnsupportedRole() throws Exception {
        try {
            NativeWorkspaceDto.parse("{\"me\":{\"email\":\"x\",\"fullName\":\"x\",\"role\":\"teacher\",\"active\":true},\"roleAccess\":{}}" );
            throw new AssertionError("missing actor id should be rejected");
        } catch (org.json.JSONException expected) { }

        try {
            NativeWorkspaceDto.parse("{\"me\":{\"id\":\"x\",\"email\":\"x\",\"fullName\":\"x\",\"role\":\"unknown\",\"active\":true},\"roleAccess\":{}}" );
            throw new AssertionError("unsupported role should be rejected");
        } catch (org.json.JSONException expected) { }
    }

    @Test
    public void parentReceivesOnlyItsWebsiteEquivalentViews() throws Exception {
        String json = "{\"me\":{\"id\":\"parent-1\",\"email\":\"p@example.test\",\"fullName\":\"Parent One\",\"role\":\"parent\",\"active\":true},\"roleAccess\":{\"parent\":{\"familyResults\":{\"view\":true}}}}";
        List<NativePortalTab> tabs = NativePortalTab.visibleTabs(NativeWorkspaceDto.parse(json));
        assertTrue(tabs.contains(NativePortalTab.MY_RESULTS));
        assertTrue(tabs.contains(NativePortalTab.TIMETABLE));
        assertFalse(tabs.contains(NativePortalTab.OVERVIEW));
        assertFalse(tabs.contains(NativePortalTab.ENTER_MARKS));
        assertTrue(tabs.contains(NativePortalTab.UPDATES));
    }

    @Test
    public void parentWithoutFamilyResultsPermissionCannotOpenCachedResults() throws Exception {
        String json = "{\"me\":{\"id\":\"parent-2\",\"email\":\"p2@example.test\",\"fullName\":\"Parent Two\",\"role\":\"parent\",\"active\":true},\"roleAccess\":{\"parent\":{\"familyResults\":{\"view\":false}}}}";
        List<NativePortalTab> tabs = NativePortalTab.visibleTabs(NativeWorkspaceDto.parse(json));
        assertFalse(tabs.contains(NativePortalTab.MY_RESULTS));
    }
}
