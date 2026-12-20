package com.mukuyujuniorschool.portal.learners;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Native offline learners CRUD. FLAG-GATED AND INERT BY DEFAULT: the
 * flag defaults off, nothing routes to the learners view while it is
 * off, and the repository refuses writes while disabled. Do not turn
 * it on until the server gaps in docs/offline-reports-and-learners.md
 * are closed (learner archive/delete and guardian_contacts are not
 * accepted by native-sync push yet, and roll has no structured
 * column). No offline-ready claim.
 */
public final class LearnerFlags {
    public static final String PREFS = "mukuyu_learner_flags";
    public static final String KEY_LEARNERS_CRUD_ENABLED = "native_learners_crud_enabled";

    private final boolean learnersCrudEnabled;

    public LearnerFlags(boolean learnersCrudEnabled) {
        this.learnersCrudEnabled = learnersCrudEnabled;
    }

    public static LearnerFlags disabled() { return new LearnerFlags(false); }

    public static LearnerFlags fromContext(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new LearnerFlags(
                prefs.getBoolean(KEY_LEARNERS_CRUD_ENABLED, false));
    }

    public boolean learnersCrudEnabled() { return learnersCrudEnabled; }

    /** Turn native learners on after a verified READY first sync. */
    public static void enableAfterSuccessfulEnrolment(Context context) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_LEARNERS_CRUD_ENABLED, true).apply();
    }
}
