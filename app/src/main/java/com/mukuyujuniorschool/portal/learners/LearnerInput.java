package com.mukuyujuniorschool.portal.learners;

/**
 * Form input for offline learner registration/editing. Only fields the
 * server sync registry carries are collected: there is no date of
 * birth (the structured entity has a column but learners sync has no
 * such field, so collecting it would silently lose it), no status
 * (archive/restore is a separate authorised action; the server
 * rejects status changes in learner upserts), and no public code
 * (server-assigned report-access credential, never client-minted).
 */
public final class LearnerInput {
    public String fullName;
    /** Required by the server on every learner upsert; 1 or higher. */
    public Integer roll;
    /** MALE or FEMALE. */
    public String gender;
    public String gradeId;
    public String streamId;
    /**
     * Optional. Blank on registration means the server assigns an
     * admission number on sync (random, uniqueness-checked there);
     * the device shows "assigned on sync" and never invents one.
     * Blank on edit keeps the existing number (it cannot be cleared,
     * matching the web form).
     */
    public String admissionNumber;

    public LearnerInput() { }

    public LearnerInput(String fullName, Integer roll, String gender,
                        String gradeId, String streamId, String admissionNumber) {
        this.fullName = fullName;
        this.roll = roll;
        this.gender = gender;
        this.gradeId = gradeId;
        this.streamId = streamId;
        this.admissionNumber = admissionNumber;
    }
}
