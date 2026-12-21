package com.mukuyujuniorschool.portal.learners;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure target selection for the portal roster "Move up" / "Move back"
 * row actions, offline edition. Move up = the next grade on this
 * device, Move back = the previous grade; the learner keeps the
 * stream with the same name in the target grade (or the target
 * grade's only stream). Anything ambiguous fails closed with a
 * teacher-safe reason instead of guessing a class: no grade beyond
 * the end of the ladder, no same-named stream among several, or the
 * current grade missing from the device replica.
 *
 * <p>Grades order by sort order, then level, then name — the same
 * ordering the replica carries from the portal. The move itself is an
 * ordinary learner upsert through the outbox (gradeId/streamId are
 * synced fields), so the server re-checks permission on push.
 * JVM unit-tested.
 */
public final class LearnerMovePolicy {
    public static final int UP = 1;
    public static final int BACK = -1;

    public static final class GradeOption {
        public final String id;
        public final String name;
        public final Integer level;
        public final int sortOrder;
        public GradeOption(String id, String name, Integer level,
                           int sortOrder) {
            this.id = id;
            this.name = name;
            this.level = level;
            this.sortOrder = sortOrder;
        }
    }

    public static final class StreamOption {
        public final String id;
        public final String gradeId;
        public final String name;
        public StreamOption(String id, String gradeId, String name) {
            this.id = id;
            this.gradeId = gradeId;
            this.name = name;
        }
    }

    public static final class Target {
        public final String gradeId;
        public final String gradeName;
        public final String streamId;
        public final String streamName;
        Target(String gradeId, String gradeName,
               String streamId, String streamName) {
            this.gradeId = gradeId;
            this.gradeName = gradeName;
            this.streamId = streamId;
            this.streamName = streamName;
        }
    }

    public static final class Decision {
        public final Target target;
        public final String reason;
        Decision(Target target, String reason) {
            this.target = target;
            this.reason = reason;
        }
        public boolean allowed() { return target != null; }
    }

    private LearnerMovePolicy() { }

    public static Decision target(List<GradeOption> grades,
                                  List<StreamOption> streams,
                                  String currentGradeId,
                                  String currentStreamName,
                                  int direction) {
        if (direction != UP && direction != BACK) {
            return new Decision(null, "Choose Move up or Move back.");
        }
        List<GradeOption> ordered = new ArrayList<GradeOption>();
        if (grades != null) {
            for (GradeOption grade : grades) {
                if (grade != null && grade.id != null) ordered.add(grade);
            }
        }
        Collections.sort(ordered, new Comparator<GradeOption>() {
            @Override public int compare(GradeOption a, GradeOption b) {
                if (a.sortOrder != b.sortOrder) {
                    return a.sortOrder < b.sortOrder ? -1 : 1;
                }
                int levelA = a.level == null ? Integer.MAX_VALUE
                        : a.level.intValue();
                int levelB = b.level == null ? Integer.MAX_VALUE
                        : b.level.intValue();
                if (levelA != levelB) return levelA < levelB ? -1 : 1;
                return String.valueOf(a.name).compareTo(String.valueOf(b.name));
            }
        });
        int current = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i).id.equals(currentGradeId)) current = i;
        }
        if (current < 0) {
            return new Decision(null,
                    "This learner's grade is not saved on this device yet. "
                            + "Sync first, then move them.");
        }
        int next = current + direction;
        if (next < 0 || next >= ordered.size()) {
            return new Decision(null, direction == UP
                    ? "This is already the highest grade on this device, "
                            + "so there is no grade to move up to."
                    : "This is already the lowest grade on this device, "
                            + "so there is no grade to move back to.");
        }
        GradeOption targetGrade = ordered.get(next);
        List<StreamOption> inGrade = new ArrayList<StreamOption>();
        if (streams != null) {
            for (StreamOption stream : streams) {
                if (stream != null && targetGrade.id.equals(stream.gradeId)) {
                    inGrade.add(stream);
                }
            }
        }
        if (inGrade.isEmpty()) {
            return new Decision(null,
                    targetGrade.name + " has no stream saved on this "
                            + "device yet. Sync first, then move them.");
        }
        StreamOption chosen = null;
        String wanted = currentStreamName == null ? ""
                : currentStreamName.trim().toUpperCase(Locale.US);
        for (StreamOption stream : inGrade) {
            if (!wanted.isEmpty() && stream.name != null
                    && wanted.equals(stream.name.trim()
                            .toUpperCase(Locale.US))) {
                chosen = stream;
                break;
            }
        }
        if (chosen == null && inGrade.size() == 1) chosen = inGrade.get(0);
        if (chosen == null) {
            return new Decision(null,
                    targetGrade.name + " has more than one stream and none "
                            + "matches this learner's current stream. Open "
                            + "the learner and choose the grade and stream "
                            + "in the edit form instead.");
        }
        return new Decision(new Target(targetGrade.id, targetGrade.name,
                chosen.id, chosen.name), null);
    }
}
