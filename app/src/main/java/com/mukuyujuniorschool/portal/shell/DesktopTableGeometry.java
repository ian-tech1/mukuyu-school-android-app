package com.mukuyujuniorschool.portal.shell;

/**
 * Shared column geometry for the desktop-density native tables
 * (marks entry, learners). Header and body MUST use these same
 * widths: separate hand-written numbers drifted (marks header summed
 * to 412dp while body rows needed 424dp, clipping/misaligning Level;
 * learners weighted the Name column independently in header and
 * body). Pure dp arithmetic so alignment at 360/390/412dp phone
 * widths is unit-tested. Tables keep their full desktop width and
 * scroll sideways; nothing is redesigned narrow.
 */
public final class DesktopTableGeometry {
    private DesktopTableGeometry() { }

    // ---- Marks entry: No. | Learner | Score | Level ----
    public static final int MARKS_ROW_PADDING_DP = 12;
    public static final int MARKS_NO_DP = 36;
    public static final int MARKS_LEARNER_DP = 168;
    /** Gap before the Score input, inside the Score column. */
    public static final int MARKS_SCORE_GAP_DP = 12;
    public static final int MARKS_SCORE_INPUT_DP = 96;
    public static final int MARKS_SCORE_COLUMN_DP =
            MARKS_SCORE_GAP_DP + MARKS_SCORE_INPUT_DP;
    /** Gap before the Level value, inside the Level column. */
    public static final int MARKS_LEVEL_GAP_DP = 8;
    public static final int MARKS_LEVEL_VALUE_DP = 80;
    public static final int MARKS_LEVEL_COLUMN_DP =
            MARKS_LEVEL_GAP_DP + MARKS_LEVEL_VALUE_DP;

    /** Full marks table width: padding + every column, header == body. */
    public static int marksTableWidthDp() {
        return 2 * MARKS_ROW_PADDING_DP + MARKS_NO_DP + MARKS_LEARNER_DP
                + MARKS_SCORE_COLUMN_DP + MARKS_LEVEL_COLUMN_DP;
    }

    /**
     * Right edge of the Score input measured from the table's left
     * edge. With the page's 16dp side padding this stays inside a
     * 360dp phone, so Score is fully visible without sideways scroll.
     */
    public static int marksScoreRightEdgeDp() {
        return MARKS_ROW_PADDING_DP + MARKS_NO_DP + MARKS_LEARNER_DP
                + MARKS_SCORE_COLUMN_DP;
    }

    // ---- Learners: select | No. | Name | Admission | Cohort |
    //      Gender | Report code ----
    public static final int LEARNERS_ROW_PADDING_DP = 12;
    public static final int[] LEARNERS_COLUMN_DP =
            {40, 44, 180, 112, 132, 72, 92};

    public static int learnersTableWidthDp() {
        int total = 2 * LEARNERS_ROW_PADDING_DP;
        for (int width : LEARNERS_COLUMN_DP) total += width;
        return total;
    }

    /** True when a table of {@code tableWidthDp} needs sideways scroll. */
    public static boolean needsHorizontalScroll(int tableWidthDp,
                                                int screenWidthDp) {
        return tableWidthDp > screenWidthDp;
    }
}
