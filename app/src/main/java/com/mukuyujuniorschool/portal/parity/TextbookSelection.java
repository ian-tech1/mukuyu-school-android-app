package com.mukuyujuniorschool.portal.parity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure learner multi-select logic for the Textbooks assign card
 * (portal textbooks-view.tsx): search + Grade / Stream / Class
 * filters, Select filtered / Clear, and quick-select groups.
 * Stream and class options are de-duplicated by label — the live
 * portal repeats NORTH/SOUTH in its Stream select and duplicates
 * quick-select chips; the offline screen must not.
 */
public final class TextbookSelection {
    private TextbookSelection() { }

    public static final class LearnerOption {
        public final String id;
        public final String name;
        public final String gradeId;
        public final String gradeName;
        public final String streamId;
        public final String streamName;
        /** "Grade · Stream" (either part may be missing). */
        public final String classLabel;

        public LearnerOption(String id, String name, String gradeId,
                             String gradeName, String streamId,
                             String streamName) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.gradeId = gradeId;
            this.gradeName = gradeName;
            this.streamId = streamId;
            this.streamName = streamName;
            StringBuilder label = new StringBuilder();
            if (gradeName != null && !gradeName.trim().isEmpty()) {
                label.append(gradeName.trim());
            }
            if (streamName != null && !streamName.trim().isEmpty()) {
                if (label.length() > 0) label.append(" \u00b7 ");
                label.append(streamName.trim());
            }
            this.classLabel = label.toString();
        }
    }

    /** A quick-select chip: label plus the learner ids it selects. */
    public static final class Group {
        public final String label;
        public final List<String> learnerIds = new ArrayList<String>();

        Group(String label) { this.label = label; }
    }

    /**
     * Filtered roster. Null/empty filter values mean "all". Stream
     * matches by name (the same NORTH/SOUTH stream exists under
     * several grades); class matches the full "Grade · Stream"
     * label; search matches name or class, case-insensitive.
     */
    public static List<LearnerOption> filter(List<LearnerOption> roster,
                                             String query, String gradeId,
                                             String streamName,
                                             String classLabel) {
        String needle = query == null ? ""
                : query.trim().toLowerCase(Locale.UK);
        List<LearnerOption> out = new ArrayList<LearnerOption>();
        if (roster == null) return out;
        for (LearnerOption learner : roster) {
            if (gradeId != null && !gradeId.isEmpty()
                    && !gradeId.equals(learner.gradeId)) continue;
            if (streamName != null && !streamName.isEmpty()
                    && !streamName.equals(learner.streamName)) continue;
            if (classLabel != null && !classLabel.isEmpty()
                    && !classLabel.equals(learner.classLabel)) continue;
            if (!needle.isEmpty()) {
                String haystack = (learner.name + " "
                        + learner.classLabel).toLowerCase(Locale.UK);
                if (!haystack.contains(needle)) continue;
            }
            out.add(learner);
        }
        return out;
    }

    /** Distinct stream names in roster order (no NORTH/SOUTH dupes). */
    public static List<String> streamNames(List<LearnerOption> roster) {
        Set<String> seen = new LinkedHashSet<String>();
        if (roster != null) {
            for (LearnerOption learner : roster) {
                if (learner.streamName != null
                        && !learner.streamName.trim().isEmpty()) {
                    seen.add(learner.streamName.trim());
                }
            }
        }
        return new ArrayList<String>(seen);
    }

    /** Distinct class labels in roster order. */
    public static List<String> classLabels(List<LearnerOption> roster) {
        Set<String> seen = new LinkedHashSet<String>();
        if (roster != null) {
            for (LearnerOption learner : roster) {
                if (!learner.classLabel.isEmpty()) {
                    seen.add(learner.classLabel);
                }
            }
        }
        return new ArrayList<String>(seen);
    }

    /**
     * Quick-select groups, de-duplicated by label: All learners,
     * then each grade, then each class. A group whose label repeats
     * (same stream name under one grade, duplicated roster rows)
     * merges into the first chip instead of appearing twice, and a
     * learner id never appears twice inside one group.
     */
    public static List<Group> quickGroups(List<LearnerOption> roster) {
        Map<String, Group> byLabel = new LinkedHashMap<String, Group>();
        if (roster == null || roster.isEmpty()) {
            return new ArrayList<Group>(byLabel.values());
        }
        Group all = group(byLabel, "All learners");
        for (LearnerOption learner : roster) {
            addOnce(all, learner.id);
            if (learner.gradeName != null
                    && !learner.gradeName.trim().isEmpty()) {
                addOnce(group(byLabel, learner.gradeName.trim()),
                        learner.id);
            }
            if (!learner.classLabel.isEmpty()
                    && !learner.classLabel.equals(
                            learner.gradeName == null ? ""
                                    : learner.gradeName.trim())) {
                addOnce(group(byLabel, learner.classLabel), learner.id);
            }
        }
        return new ArrayList<Group>(byLabel.values());
    }

    private static Group group(Map<String, Group> byLabel, String label) {
        Group group = byLabel.get(label);
        if (group == null) {
            group = new Group(label);
            byLabel.put(label, group);
        }
        return group;
    }

    private static void addOnce(Group group, String learnerId) {
        if (learnerId != null && !group.learnerIds.contains(learnerId)) {
            group.learnerIds.add(learnerId);
        }
    }

    /** Select filtered: union the filtered ids into the selection. */
    public static int selectFiltered(Set<String> selected,
                                     List<LearnerOption> filtered) {
        int added = 0;
        if (selected == null || filtered == null) return 0;
        for (LearnerOption learner : filtered) {
            if (learner.id != null && selected.add(learner.id)) added++;
        }
        return added;
    }

    /** Quick-select chip tap: union the group into the selection. */
    public static int selectGroup(Set<String> selected, Group group) {
        int added = 0;
        if (selected == null || group == null) return 0;
        for (String id : group.learnerIds) {
            if (selected.add(id)) added++;
        }
        return added;
    }
}
