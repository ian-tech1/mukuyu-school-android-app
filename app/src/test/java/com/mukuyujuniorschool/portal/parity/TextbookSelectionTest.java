package com.mukuyujuniorschool.portal.parity;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class TextbookSelectionTest {
    private static TextbookSelection.LearnerOption learner(
            String id, String name, String gradeId, String grade,
            String streamId, String stream) {
        return new TextbookSelection.LearnerOption(id, name, gradeId,
                grade, streamId, stream);
    }

    private static List<TextbookSelection.LearnerOption> roster() {
        return Arrays.asList(
                learner("l1", "Amina", "g7", "Grade 7", "s7n", "NORTH"),
                learner("l2", "Baraka", "g7", "Grade 7", "s7s", "SOUTH"),
                learner("l3", "Chao", "g8", "Grade 8", "s8n", "NORTH"),
                learner("l4", "Dalia", "g8", "Grade 8", "s8n", "NORTH"));
    }

    @Test
    public void streamAndClassOptionsAreDeduped() {
        // Live portal repeats NORTH/SOUTH; offline must not.
        assertEquals(Arrays.asList("NORTH", "SOUTH"),
                TextbookSelection.streamNames(roster()));
        assertEquals(Arrays.asList("Grade 7 \u00b7 NORTH",
                        "Grade 7 \u00b7 SOUTH", "Grade 8 \u00b7 NORTH"),
                TextbookSelection.classLabels(roster()));
    }

    @Test
    public void quickGroupsAreDedupedAndComplete() {
        List<TextbookSelection.Group> groups =
                TextbookSelection.quickGroups(roster());
        Set<String> labels = new LinkedHashSet<String>();
        for (TextbookSelection.Group group : groups) {
            assertTrue("duplicate chip " + group.label,
                    labels.add(group.label));
            assertEquals(group.learnerIds.size(),
                    new LinkedHashSet<String>(group.learnerIds).size());
        }
        assertEquals("All learners", groups.get(0).label);
        assertEquals(4, groups.get(0).learnerIds.size());
        TextbookSelection.Group grade8 = null;
        for (TextbookSelection.Group group : groups) {
            if ("Grade 8".equals(group.label)) grade8 = group;
        }
        assertEquals(Arrays.asList("l3", "l4"), grade8.learnerIds);
    }

    @Test
    public void filterCombinesSearchGradeStreamClass() {
        assertEquals(2, TextbookSelection.filter(roster(), "", "g7",
                null, null).size());
        // Stream matches by name across grades.
        assertEquals(3, TextbookSelection.filter(roster(), "", null,
                "NORTH", null).size());
        assertEquals(1, TextbookSelection.filter(roster(), "amin",
                null, null, null).size());
        assertEquals(2, TextbookSelection.filter(roster(), "", null,
                null, "Grade 8 \u00b7 NORTH").size());
        assertEquals(0, TextbookSelection.filter(roster(), "zzz",
                null, null, null).size());
        assertEquals(4, TextbookSelection.filter(roster(), null, null,
                null, null).size());
    }

    @Test
    public void selectFilteredAndGroupUnionWithoutDuplicates() {
        Set<String> selected = new LinkedHashSet<String>();
        selected.add("l1");
        int added = TextbookSelection.selectFiltered(selected,
                TextbookSelection.filter(roster(), "", "g7", null, null));
        assertEquals(1, added);
        assertEquals(new LinkedHashSet<String>(
                Arrays.asList("l1", "l2")), selected);
        TextbookSelection.Group all =
                TextbookSelection.quickGroups(roster()).get(0);
        assertEquals(2, TextbookSelection.selectGroup(selected, all));
        assertEquals(4, selected.size());
        selected.clear();
        assertTrue(selected.isEmpty());
    }
}
